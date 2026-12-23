package com.mealmind.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mealmind.dto.feedback.FeedbackRequest;
import com.mealmind.dto.meal.MealRequest;
import com.mealmind.entity.RequestTraceRow;
import com.mealmind.enums.SourceMode;
import com.mealmind.model.MealItem;
import com.mealmind.model.PendingQuestion;
import com.mealmind.model.SessionState;
import com.mealmind.model.SlotBundle;
import com.mealmind.service.feedback.FeedbackService;
import com.mealmind.service.meal.MealService;
import com.mealmind.service.session.SessionStateService;
import com.mealmind.service.trace.AgentTraceService;
import com.mealmind.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Who can reach what, through the real filter chain, real tokens and the real database. Ann attacks, Bob owns the
 * data. Every request of Ann also carries the old X-User-Id header with Bob's id, which must have no effect at all.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestUsers.class)
@Transactional
class ApiAccessIntegrationTest {

    /** The endpoints that are public on purpose. Everything else under /api needs a login. */
    private static final List<String> PUBLIC = List.of(
            "POST /api/v1/auth/register", "POST /api/v1/auth/login",
            "GET /api/v1/meals/public", "GET /api/v1/slot-options",
            "GET /api/v1/evaluations", "GET /api/v1/evaluations/{runId}",
            "GET /api/v1/evaluations/{runId}/cases", "GET /api/v1/evaluations/{runId}/cases/{caseId}",
            "GET /api/v1/evaluations/compare", "GET /api/v1/evaluations/latency");

    private static final String MEAL = "{\"name\":\"Hijacked\",\"mealTime\":[\"Lunch\"],\"userId\":%d,\"ownerUserId\":%d}";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestUsers users;
    @Autowired
    private MealService mealService;
    @Autowired
    private SessionStateService sessionStateService;
    @Autowired
    private FeedbackService feedbackService;
    @Autowired
    private AgentTraceService agentTraceService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    private long ann;
    private long bob;
    private long bobsMeal;
    private String bobsSession;
    private String bobsTrace;

    @BeforeEach
    void bobHasData() {
        ann = users.create();
        bob = users.create();
        bobsMeal = mealService.createPersonalMeal(bob, new MealRequest("Bob's noodles", List.of("Lunch"), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), null, null, null, null)).id();
        bobsSession = sessionStateService.create(bob, SourceMode.PERSONAL).sessionId();
        feedbackService.save(bob, new FeedbackRequest(bobsSession, 1L, "LIKE", 5, null));

        RequestTraceRow trace = new RequestTraceRow();
        bobsTrace = "trace_it_" + UUID.randomUUID();
        trace.setTraceId(bobsTrace);
        trace.setSessionId(bobsSession);
        trace.setUserId(bob);
        trace.setStatus("SUCCESS");
        trace.setEventCount(0);
        trace.setTraceJson("[]");
        agentTraceService.insert(trace);
    }

    private ResultActions as(long userId, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", users.bearer(userId))
                .contentType(MediaType.APPLICATION_JSON));
    }

    private ResultActions asAnn(MockHttpServletRequestBuilder request) throws Exception {
        return as(ann, request.header("X-User-Id", bob));
    }

    private Long owner(String table, String key, Object value) {
        return jdbc.queryForObject("SELECT user_id FROM " + table + " WHERE " + key + " = ?", Long.class, value);
    }

    // ---- login required ----

    /** Walks over every endpoint the application really has, so a new one cannot be forgotten here. */
    @Test
    void everyApiEndpointNeedsALoginUnlessItIsListedAsPublic() throws Exception {
        List<String> closed = new ArrayList<>();
        List<String> open = new ArrayList<>();
        for (var mapping : mappings.getHandlerMethods().keySet()) {
            for (String path : mapping.getPatternValues()) {
                if (!path.startsWith("/api/")) {
                    continue;
                }
                for (RequestMethod method : mapping.getMethodsCondition().getMethods()) {
                    String url = path.replaceAll("\\{[^}]+}", "1");
                    int status = mockMvc.perform(request(HttpMethod.valueOf(method.name()), url)
                                    .header("X-User-Id", bob).contentType(MediaType.APPLICATION_JSON).content("{}"))
                            .andReturn().getResponse().getStatus();
                    (status == 401 ? closed : open).add(method + " " + path);
                }
            }
        }

        assertThat(open).containsExactlyInAnyOrderElementsOf(PUBLIC);
        // the 11 that used to read the header, /auth/me, /recommend/resume, /traces/{traceId}/verdict and /traces/export
        assertThat(closed).hasSize(15);
    }

    @Test
    void anUnknownUrlIsClosedToVisitorsAndA404ForUsers() throws Exception {
        mockMvc.perform(get("/api/v1/nothing")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/nothing")).andExpect(status().isUnauthorized());
        as(ann, get("/api/v1/nothing")).andExpect(status().isNotFound());
        mockMvc.perform(get("/index.html")).andExpect(status().isOk());
    }

    // ---- personal meals ----

    @Test
    void theMealListOnlyShowsTheOwnMeals() throws Exception {
        asAnn(get("/api/v1/meals/personal")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        as(bob, get("/api/v1/meals/personal")).andExpect(jsonPath("$[0].name").value("Bob's noodles"));
    }

    @Test
    void aNewMealBelongsToTheTokenWhateverTheHeaderAndTheBodySay() throws Exception {
        asAnn(post("/api/v1/meals/personal").content(MEAL.formatted(bob, bob))).andExpect(status().isOk());

        assertThat(mealService.findPersonalMeals(ann)).extracting(MealItem::name).containsExactly("Hijacked");
        assertThat(mealService.findPersonalMeals(bob)).extracting(MealItem::name).containsExactly("Bob's noodles");
    }

    @Test
    void anotherUsersMealCannotBeChangedOrDeletedAndLooksLikeAMissingOne() throws Exception {
        String foreign = asAnn(put("/api/v1/meals/personal/" + bobsMeal).content(MEAL.formatted(bob, bob)))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        String missing = asAnn(put("/api/v1/meals/personal/999999999").content(MEAL.formatted(bob, bob)))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(foreign).isEqualTo(missing);
        asAnn(delete("/api/v1/meals/personal/" + bobsMeal)).andExpect(status().isNotFound());

        assertThat(mealService.findPersonalMeals(bob)).extracting(MealItem::name).containsExactly("Bob's noodles");
        as(bob, delete("/api/v1/meals/personal/" + bobsMeal)).andExpect(status().isOk());
    }

    // ---- sessions, recommendations, feedback ----

    @Test
    void aNewSessionBelongsToTheToken() throws Exception {
        String body = asAnn(post("/api/v1/sessions")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(owner("session_state", "id", objectMapper.readTree(body).get("sessionId").asText())).isEqualTo(ann);
    }

    @Test
    void anotherUsersSessionCannotBeUsedForRecommendations() throws Exception {
        String url = "/api/v1/sessions/" + bobsSession + "/recommend";
        String message = "{\"message\":\"something for lunch\",\"userId\":" + bob + "}";

        asAnn(post(url).content(message)).andExpect(status().isNotFound());
        as(bob, post(url).content(message)).andExpect(status().isOk())
                .andExpect(jsonPath("$.meals[*].name", hasItem("Bob's noodles")));
    }

    @Test
    void anotherUsersQuestionCannotBeAnsweredAndLooksLikeAMissingOne() throws Exception {
        String url = "/api/v1/sessions/" + bobsSession + "/recommend/resume";
        String answer = "{\"threadId\":\"run_it_1\",\"decision\":\"raise_budget\",\"maxPrice\":9,\"userId\":" + bob + "}";
        SessionState session = sessionStateService.find(bobsSession, bob);
        sessionStateService.save(new SessionState(bobsSession, bob, session.phase(), session.sourceMode(),
                new SlotBundle(List.of("Lunch"), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()),
                List.of(), new PendingQuestion("run_it_1", new BigDecimal("3"), List.of(), false, true)));

        asAnn(post(url).content(answer)).andExpect(status().isNotFound());
        assertThat(sessionStateService.find(bobsSession, bob).question().open()).isTrue();

        as(bob, post(url).content(answer.replace("run_it_1", "run_it_2"))).andExpect(status().isNotFound());
        as(bob, post(url).content(answer)).andExpect(status().isOk());
        as(bob, post(url).content(answer)).andExpect(status().isConflict());
    }

    @Test
    void theRecommendationLimitCountsPerUser() throws Exception {
        String url = "/api/v1/sessions/" + bobsSession + "/recommend";
        List<Integer> statuses = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            statuses.add(as(bob, post(url).content("{\"message\":\"lunch\"}")).andReturn().getResponse().getStatus());
        }

        assertThat(statuses).containsExactly(200, 200, 200, 200, 200, 429);
        // Ann is not affected: she gets the usual answer for a session that is not hers
        asAnn(post(url).content("{\"message\":\"lunch\"}")).andExpect(status().isNotFound());
    }

    @Test
    void feedbackIsStoredUnderTheTokenAndNeverUnderAnotherUser() throws Exception {
        asAnn(post("/api/v1/feedback").content("{\"sessionId\":\"sess_by_ann\",\"itemId\":2,\"action\":\"DISLIKE\"}"))
                .andExpect(status().isOk());

        assertThat(owner("recommend_feedback", "session_id", "sess_by_ann")).isEqualTo(ann);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recommend_feedback WHERE user_id = ?", Integer.class, bob))
                .isEqualTo(1);
    }

    // ---- traces ----

    @Test
    void anotherUsersTracesCannotBeRead() throws Exception {
        String day = LocalDateTime.now().minusDays(2).withNano(0).toString();
        String later = LocalDateTime.now().plusDays(2).withNano(0).toString();
        MockHttpServletRequestBuilder[] lists = {
                get("/api/v1/debug/traces").param("startAt", day).param("endAt", later),
                get("/api/v1/debug/sessions/" + bobsSession + "/traces")};

        asAnn(get("/api/v1/debug/traces/" + bobsTrace)).andExpect(status().isNotFound());
        for (MockHttpServletRequestBuilder list : lists) {
            asAnn(list).andExpect(status().isOk()).andExpect(jsonPath("$[*].traceId", not(hasItem(bobsTrace))));
        }
        as(bob, get("/api/v1/debug/traces/" + bobsTrace)).andExpect(status().isOk());
        as(bob, get("/api/v1/debug/traces").param("startAt", day).param("endAt", later))
                .andExpect(jsonPath("$[*].traceId", hasItem(bobsTrace)));
    }

    @Test
    void anotherUsersTraceCannotBeLabeled() throws Exception {
        asAnn(put("/api/v1/debug/traces/" + bobsTrace + "/label").content("{\"labelNote\":\"by ann\"}"))
                .andExpect(status().isNotFound());

        assertThat(agentTraceService.findByTraceId(bob, bobsTrace).getLabelNote()).isNull();
    }

    // ---- the database agrees ----

    @Test
    void dataOfAUserWhoDoesNotExistIsRefusedByTheDatabase() {
        long nobody = Long.MAX_VALUE;
        for (Map.Entry<String, String> insert : Map.of(
                "session_state", "(id, user_id, phase, slots, last_recommendations) VALUES ('s', ?, 'START', '{}', '[]')",
                "recommend_feedback", "(user_id, session_id, action) VALUES (?, 's', 'LIKE')",
                "meal_item", "(owner_user_id, source_type, name, meal_time, mood, scene, health_goal, cuisine, taste,"
                        + " convenience) VALUES (?, 'PERSONAL', 'x', '[]', '[]', '[]', '[]', '[]', '[]', '[]')"
        ).entrySet()) {
            assertThatThrownBy(() -> jdbc.update("INSERT INTO " + insert.getKey() + " " + insert.getValue(), nobody))
                    .as(insert.getKey()).isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("foreign key constraint");
        }
    }
}
