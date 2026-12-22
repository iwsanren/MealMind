package com.mealmind.controller.trace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mealmind.dto.meal.MealRequest;
import com.mealmind.entity.RequestTraceRow;
import com.mealmind.enums.SourceMode;
import com.mealmind.service.meal.MealService;
import com.mealmind.service.session.SessionStateService;
import com.mealmind.service.trace.AgentTraceService;
import com.mealmind.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Label a run and export it, through the real filter chain and the real database. All texts are invented. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestUsers.class)
@Transactional
class TraceVerdictIntegrationTest {

    private static final String TRACES = "/api/v1/debug/traces";
    private static final String GOOD = """
            {"verdict":"GOOD","failureReasons":[],"expectedOutcome":"MEAL","note":"secret note",
             "trueConstraints":{"maxPrice":12.5,"excludeAllergens":["milk"],"requiresHighProtein":false,
                                "minProteinG":null,"mealTime":"Lunch"}}""";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private TestUsers users;
    @Autowired
    private MealService mealService;
    @Autowired
    private SessionStateService sessionStateService;
    @Autowired
    private AgentTraceService agentTraceService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;

    private long ann;
    private long bob;
    private long soup;
    private long mystery;
    private String session;
    private String trace;

    @BeforeEach
    void annRanTheAgentOnHerOwnMeals() {
        ann = users.create();
        bob = users.create();
        soup = meal("Test soup", new BigDecimal("6.50"), List.of());
        mystery = meal("Test mystery", null, null);
        session = sessionStateService.create(ann, SourceMode.PERSONAL).sessionId();
        trace = trace(session, soup);
    }

    private long meal(String name, BigDecimal price, List<String> allergens) {
        return mealService.createPersonalMeal(ann, new MealRequest(name, List.of("Lunch"), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), price, null, null, allergens)).id();
    }

    private String trace(String sessionId, long mealId) {
        RequestTraceRow row = new RequestTraceRow();
        row.setTraceId("trace_it_" + UUID.randomUUID());
        row.setSessionId(sessionId);
        row.setUserId(ann);
        row.setStatus("SUCCESS");
        row.setEventCount(2);
        row.setTraceJson("""
                [{"type":"run_start","user_message":"A test lunch, at most 12.50, no milk."},
                 {"type":"final","candidates_seen":[{"id":%d}],"recommendation":{"meal_id":%d}}]
                """.formatted(mealId, mealId));
        agentTraceService.insert(row);
        return row.getTraceId();
    }

    private ResultActions as(long user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", users.bearer(user))
                .contentType(MediaType.APPLICATION_JSON));
    }

    private ResultActions label(String traceId, String body) throws Exception {
        return as(ann, put(TRACES + "/" + traceId + "/verdict").content(body));
    }

    private String exportText(long user, SourceMode library) throws Exception {
        return as(user, get(TRACES + "/export").param("sourceMode", library.name())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private JsonNode export(SourceMode library) throws Exception {
        return objectMapper.readTree(exportText(ann, library));
    }

    private static List<String> keys(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private JsonNode firstOf(String evaluationFile) throws IOException {
        return objectMapper.readTree(Path.of("..", "evaluation", evaluationFile).toFile()).get(0);
    }

    @Test
    void aLabelIsStoredAndTheTraceIsNoLongerUnlabeled() throws Exception {
        MockHttpServletRequestBuilder unlabeled = get(TRACES).param("onlyUnlabeled", "true")
                .param("startAt", LocalDateTime.now().minusDays(2).withNano(0).toString())
                .param("endAt", LocalDateTime.now().plusDays(2).withNano(0).toString());
        as(ann, unlabeled).andExpect(jsonPath("$[*].traceId", hasItem(trace)));

        label(trace, GOOD).andExpect(status().isOk());

        as(ann, get(TRACES + "/" + trace)).andExpect(jsonPath("$.verdict").value("GOOD"))
                .andExpect(jsonPath("$.expectedOutcome").value("MEAL"))
                .andExpect(jsonPath("$.labelNote").value("secret note"))
                .andExpect(jsonPath("$.labeledBy").value(ann))
                .andExpect(jsonPath("$.labeledAt").isNotEmpty());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM diet_request_trace WHERE user_id = ? AND labeled_at IS NULL",
                Integer.class, ann)).isZero();
    }

    @Test
    void aContradictionAnUnknownWordAndABadLibraryAreBadRequests() throws Exception {
        label(trace, GOOD.replace("[]", "[\"claim_fail\"]")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A GOOD run has no failure reasons"));
        label(trace, GOOD.replace("GOOD", "PERFECT")).andExpect(status().isBadRequest());
        label(trace, GOOD.replace("\"Lunch\"", "\"Midnight\"")).andExpect(status().isBadRequest());
        as(ann, get(TRACES + "/export").param("sourceMode", "ALL")).andExpect(status().isBadRequest());
        as(ann, get(TRACES + "/export")).andExpect(status().isBadRequest());
    }

    @Test
    void nobodyElseCanLabelTheTraceOrFindItInTheirExport() throws Exception {
        as(bob, put(TRACES + "/" + trace + "/verdict").content(GOOD)).andExpect(status().isNotFound());
        assertThat(agentTraceService.findByTraceId(ann, trace).getVerdict()).isNull();

        label(trace, GOOD).andExpect(status().isOk());
        JsonNode bobs = objectMapper.readTree(exportText(bob, SourceMode.PERSONAL));

        assertThat(bobs.get("cases")).isEmpty();
        assertThat(bobs.get("catalog")).isEmpty();
    }

    @Test
    void theExportHasTheFormatOfTheEvaluationFilesAndNoIdentity() throws Exception {
        label(trace, GOOD).andExpect(status().isOk());

        String text = exportText(ann, SourceMode.PERSONAL);
        JsonNode export = objectMapper.readTree(text);
        JsonNode example = export.get("cases").get(0);
        JsonNode meal = export.get("catalog").get(0);

        List<String> caseFields = keys(firstOf("cases.json"));
        caseFields.remove("user_id");
        assertThat(keys(example)).containsAll(caseFields).doesNotContain("user_id");
        assertThat(keys(meal)).containsExactlyElementsOf(keys(firstOf("catalog.json")));
        assertThat(text).doesNotContain(session).doesNotContain(trace).doesNotContain("secret note");

        assertThat(example.get("id").asText()).startsWith("real_");
        assertThat(example.get("category").asText()).isEqualTo("real");
        assertThat(example.get("user_message").asText()).isEqualTo("A test lunch, at most 12.50, no milk.");
        assertThat(example.get("max_price").asDouble()).isEqualTo(12.5);
        assertThat(example.get("exclude_allergens").toString()).isEqualTo("[\"milk\"]");
        assertThat(example.get("meal_time").asText()).isEqualTo("Lunch");
        assertThat(example.get("menu_changed_since_run").asBoolean()).isFalse();

        assertThat(export.get("catalog")).hasSize(2);
        assertThat(meal.get("sourceType").asText()).isEqualTo("PUBLIC");
        assertThat(meal.get("ownerUserId").isNull()).isTrue();
        assertThat(meal.get("allergens").toString()).isEqualTo("[]");                                  // none
        assertThat(export.get("catalog").get(1).get("allergens").isNull()).isTrue();                   // unknown
        assertThat(export.get("catalog").get(1).get("price").isNull()).isTrue();
    }

    @Test
    void onlyADislikeFromBeforeTheRunThatStillHoldsCounts() throws Exception {
        label(trace, GOOD).andExpect(status().isOk());
        react(soup, "DISLIKE", 3);
        react(soup, "LIKE", 2);            // changed their mind before the run
        react(mystery, "DISLIKE", 2);
        react(mystery, "LIKE", -1);        // after the run
        react(999_999_999L, "DISLIKE", 2); // not on this menu

        assertThat(export(SourceMode.PERSONAL).get("cases").get(0).get("disliked_meal_ids").toString())
                .isEqualTo("[" + mystery + "]");
    }

    private void react(long meal, String action, int hoursBeforeTheRun) {
        jdbc.update("INSERT INTO recommend_feedback (user_id, session_id, item_id, action, created_at)"
                + " VALUES (?, ?, ?, ?, NOW() - INTERVAL ? HOUR)", ann, session, meal, action, hoursBeforeTheRun);
    }

    @Test
    void aCaseWhoseMealIsGoneIsMarked() throws Exception {
        label(trace, GOOD).andExpect(status().isOk());
        String other = trace(session, 999_999_999L); // the agent saw a meal that is gone now
        label(other, GOOD).andExpect(status().isOk());

        assertThat(export(SourceMode.PERSONAL).get("cases").findValuesAsText("menu_changed_since_run"))
                .containsExactly("true", "false"); // newest first
    }

    @Test
    void aCaseIsMarkedWhenAMealWasChangedAfterTheRun() throws Exception {
        label(trace, GOOD).andExpect(status().isOk());
        jdbc.update("UPDATE meal_item SET updated_at = NOW() + INTERVAL 1 HOUR WHERE id = ?", soup);

        assertThat(export(SourceMode.PERSONAL).get("cases").findValuesAsText("menu_changed_since_run"))
                .containsExactly("true");
    }

    @Test
    void labeledTracesThatCannotBeUsedAreCounted() throws Exception {
        label(trace, GOOD).andExpect(status().isOk());
        String unconfirmed = trace(session, soup);
        label(unconfirmed, "{\"verdict\":\"GOOD\",\"expectedOutcome\":\"MEAL\"}").andExpect(status().isOk());
        String fromAScript = trace("no_such_chat", soup);
        label(fromAScript, GOOD).andExpect(status().isOk());

        JsonNode own = export(SourceMode.PERSONAL);
        assertThat(own.get("cases")).hasSize(1);
        assertThat(own.get("skipped").toString())
                .isEqualTo("{\"notConfirmed\":1,\"otherLibrary\":0,\"unusable\":1}");
        JsonNode shared = export(SourceMode.PUBLIC);
        assertThat(shared.get("cases")).isEmpty();
        assertThat(shared.get("skipped").get("otherLibrary").asInt()).isEqualTo(2);
        assertThat(shared.get("catalog").findValuesAsText("name")).doesNotContain("Test soup");
    }
}
