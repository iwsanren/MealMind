import { vi } from 'vitest'

/** A door the test opens by hand: an async route awaits `opened`, and the test calls `open()` when ready. */
export function gate() {
  let open!: () => void
  const opened = new Promise<void>((resolve) => {
    open = resolve
  })
  return { opened, open }
}

export interface RecordedCall {
  method: string
  /** Path and query string, e.g. "/api/v1/evaluations/run-1/cases?limit=100" */
  path: string
  body: unknown
  headers: Record<string, string>
}

/**
 * A route answer: JSON data, a function that computes it from the call, or `failWith(status)`. Written as a union
 * without `unknown` on purpose: with `unknown` TypeScript could not infer the `call` parameter of an arrow function.
 */
type Answer = string | number | boolean | null | undefined | object | ((call: RecordedCall) => unknown)

const FAIL = Symbol('fail')
interface Failure {
  [FAIL]: number
  message?: string
}

/** Makes the route answer with an HTTP error status, and with the backend's {"message": ...} body when given one. */
export function failWith(status: number, message?: string): Failure {
  return { [FAIL]: status, message }
}

function isFailure(answer: unknown): answer is Failure {
  return typeof answer === 'object' && answer !== null && FAIL in answer
}

/**
 * Replaces fetch with a route table keyed by "METHOD /path" (no query string). Every call is recorded. A request
 * with no route throws, so a test never silently talks to something it did not set up. An answer of `undefined`
 * becomes an empty body (like a 204). Pass `delayMs` to keep answers pending, e.g. to see a loading state.
 */
export function mockApi(routes: Record<string, Answer>, options: { delayMs?: number } = {}) {
  const calls: RecordedCall[] = []

  const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
    const url = new URL(String(input), 'http://localhost')
    const method = (init?.method ?? 'GET').toUpperCase()
    const call: RecordedCall = {
      method,
      path: url.pathname + url.search,
      body: init?.body ? JSON.parse(String(init.body)) : undefined,
      headers: (init?.headers ?? {}) as Record<string, string>,
    }
    calls.push(call)

    const key = `${method} ${url.pathname}`
    if (!(key in routes)) throw new Error(`mockApi: no route for ${key}`)
    if (options.delayMs) await new Promise((resolve) => setTimeout(resolve, options.delayMs))

    const route = routes[key]
    // A route function may be async, e.g. to hold the answer back until the test lets it go (see `gate`).
    const answer = typeof route === 'function' ? await (route as (c: RecordedCall) => unknown)(call) : route
    if (isFailure(answer)) {
      const body = answer.message === undefined ? '' : JSON.stringify({ message: answer.message })
      return new Response(body, { status: answer[FAIL] })
    }
    return new Response(answer === undefined ? '' : JSON.stringify(answer), { status: 200 })
  })

  vi.stubGlobal('fetch', fetchMock)

  return {
    calls,
    fetchMock,
    /** Calls whose method and path (without the query string) match. */
    callsTo: (route: string) => calls.filter((c) => `${c.method} ${c.path.split('?')[0]}` === route),
  }
}
