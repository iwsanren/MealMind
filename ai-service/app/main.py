import asyncio
import logging
from contextlib import AsyncExitStack, asynccontextmanager, suppress
from datetime import timedelta
from typing import Any

import openai
from fastapi import APIRouter, Depends, FastAPI, HTTPException, Request
from openai import AsyncOpenAI

from app import llm
from app.agent_graph import RunBusy, RunFinished, RunNotFound
from app.auth import check_service_tokens, require_service_token
from app.backend import BackendClient
from app.cleanup import sweep, sweep_forever
from app.config import Settings, get_settings
from app.nutrition import NutritionReference
from app.rate_limit import limit_rate
from app.recommend import RecommendRequest, RecommendResponse, ResumeRequest, resume_recommendation, run_recommendation
from app.spend import NO_USER, UNKNOWN_CALL_USD, BudgetExceeded, check_price_known, ledger_from

logger = logging.getLogger("ai-service")


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings = get_settings()
    check_service_tokens(settings)
    check_price_known(settings.agent_model)
    app.state.checkpointer_lock = asyncio.Lock()     # a new one per start: a lock belongs to one event loop
    # Only the LangGraph engine saves runs. In the background, so that a slow backend cannot delay the start.
    cleaner = None
    if settings.agent_engine == "langgraph":
        cleaner = asyncio.create_task(sweep_forever(lambda: clean_up(app, settings),
                                                    timedelta(minutes=settings.agent_pause_sweep_minutes)))
    yield
    if cleaner is not None:       # first, because it uses the connections that are closed below
        cleaner.cancel()
        with suppress(asyncio.CancelledError):
            await cleaner
    # One shared client per process (connection pool), closed on shutdown instead of leaked per request.
    client = getattr(app.state, "llm_client", None)
    if client is not None:
        await client.close()
    backend = getattr(app.state, "backend_client", None)
    if backend is not None:
        await backend.aclose()
    stack = getattr(app.state, "checkpointer_stack", None)
    if stack is not None:
        await stack.aclose()


app = FastAPI(title="MealMind AI Service", lifespan=lifespan)
# Everything that spends money goes on this router, which first checks the caller and then the rate limit. In this order
# a stranger cannot use up the limit of the backend.
paid = APIRouter(dependencies=[Depends(require_service_token), Depends(limit_rate)])


def get_client(request: Request, settings: Settings = Depends(get_settings)) -> AsyncOpenAI:
    client = getattr(request.app.state, "llm_client", None)
    if client is None:
        try:
            client = llm.make_client(settings)
        except llm.LlmNotConfigured:
            raise HTTPException(status_code=503, detail="OPENAI_API_KEY is not configured") from None
        request.app.state.llm_client = client
    return client


def shared_backend(app: FastAPI, settings: Settings) -> BackendClient:
    backend = getattr(app.state, "backend_client", None)
    if backend is None:
        backend = BackendClient.from_settings(settings)
        app.state.backend_client = backend
    return backend


def get_backend(request: Request, settings: Settings = Depends(get_settings)) -> BackendClient:
    return shared_backend(request.app, settings)


def get_nutrition(request: Request, settings: Settings = Depends(get_settings)) -> NutritionReference:
    nutrition = getattr(request.app.state, "nutrition", None)
    if nutrition is None:
        nutrition = NutritionReference.from_file(settings.nutrition_reference_file)
        request.app.state.nutrition = nutrition
    return nutrition


async def shared_checkpointer(app: FastAPI, settings: Settings) -> Any:
    """The SQLite store for paused runs, opened on first use and closed at shutdown."""
    async with app.state.checkpointer_lock:     # the clean-up and a request may both be the first user
        saver = getattr(app.state, "checkpointer", None)
        if saver is None:
            from langgraph.checkpoint.sqlite.aio import AsyncSqliteSaver
            settings.agent_checkpoint_db.parent.mkdir(parents=True, exist_ok=True)
            stack = AsyncExitStack()
            saver = await stack.enter_async_context(AsyncSqliteSaver.from_conn_string(str(settings.agent_checkpoint_db)))
            app.state.checkpointer_stack = stack
            app.state.checkpointer = saver
        return saver


async def clean_up(app: FastAPI, settings: Settings) -> None:
    """One sweep over the saved runs. No file yet means nothing was ever saved, and a sweep must not create one."""
    if settings.agent_checkpoint_db.exists():
        await sweep(await shared_checkpointer(app, settings), shared_backend(app, settings),
                    ttl=timedelta(minutes=settings.agent_pause_ttl_minutes))


@app.get("/health")
async def health() -> dict[str, str]:
    return {"status": "ok"}


@paid.post("/ping")
async def ping(
    client: AsyncOpenAI = Depends(get_client),
    settings: Settings = Depends(get_settings),
) -> dict[str, str]:
    if not settings.openai_model:
        raise HTTPException(status_code=503, detail="OPENAI_MODEL is not configured")
    ledger = ledger_from(settings)
    try:
        ledger.start_call(NO_USER)
        ledger.add(NO_USER, UNKNOWN_CALL_USD)     # far more than it costs; the model here may have no known price
        reply = await llm.ping(client, settings.openai_model)
    except BudgetExceeded as e:
        raise HTTPException(status_code=429, detail=str(e)) from e
    except openai.APIStatusError as e:
        # Log only the status code and class; never the request, headers or key.
        logger.warning("OpenAI call failed: %s (status %s)", type(e).__name__, e.status_code)
        raise HTTPException(status_code=502, detail=f"OpenAI returned HTTP {e.status_code}") from e
    except openai.OpenAIError as e:
        logger.warning("OpenAI call failed: %s", type(e).__name__)
        raise HTTPException(status_code=502, detail="Could not reach OpenAI") from e
    return {"status": "ok", "model": settings.openai_model, "reply": reply}


@paid.post("/v1/recommend", response_model=RecommendResponse)
async def recommend(
    body: RecommendRequest,
    request: Request,
    client: AsyncOpenAI = Depends(get_client),
    backend: BackendClient = Depends(get_backend),
    nutrition: NutritionReference = Depends(get_nutrition),
    settings: Settings = Depends(get_settings),
) -> RecommendResponse:
    """One agent run. A run that ends without a verified answer is still HTTP 200 with a non-SUCCESS status; HTTP errors
    are reserved for bad requests (400/422) and a missing LLM configuration (503). With allow_questions the run may end
    with status NEEDS_INPUT (a question for the user); continue it with POST /v1/recommend/{thread_id}/resume."""
    checkpointer = None
    if body.allow_questions:
        if settings.agent_engine != "langgraph":
            raise HTTPException(status_code=400, detail="allow_questions needs AGENT_ENGINE=langgraph")
        checkpointer = await shared_checkpointer(request.app, settings)
    return await run_recommendation(body, client=client, backend=backend, nutrition=nutrition, settings=settings,
                                    checkpointer=checkpointer)


@paid.post("/v1/recommend/{thread_id}/resume", response_model=RecommendResponse)
async def resume(
    thread_id: str,
    body: ResumeRequest,
    request: Request,
    client: AsyncOpenAI = Depends(get_client),
    backend: BackendClient = Depends(get_backend),
    nutrition: NutritionReference = Depends(get_nutrition),
    settings: Settings = Depends(get_settings),
) -> RecommendResponse:
    """Continue a paused run with the person's answer. 404: no paused run with this id for this user. 409: it already
    finished, or another request is answering it at this moment. 422: the answer cannot be right (e.g. a lower budget). The saved run survives a restart of this service."""
    if settings.agent_engine != "langgraph":
        raise HTTPException(status_code=400, detail="resume needs AGENT_ENGINE=langgraph")
    checkpointer = await shared_checkpointer(request.app, settings)
    try:
        return await resume_recommendation(thread_id, body, client=client, backend=backend, nutrition=nutrition,
                                           settings=settings, checkpointer=checkpointer)
    except RunNotFound:
        raise HTTPException(status_code=404, detail="no paused run with this id") from None
    except RunFinished:
        raise HTTPException(status_code=409, detail="this run has already finished") from None
    except RunBusy:
        raise HTTPException(status_code=409, detail="this run is being answered right now") from None
    except ValueError as e:
        raise HTTPException(status_code=422, detail=str(e)) from e


app.include_router(paid)
