package com.mealmind.controller.internal;

import com.mealmind.dto.feedback.FeedbackRequest;
import com.mealmind.service.feedback.FeedbackService;
import com.mealmind.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static com.mealmind.support.ServiceCalls.aiService;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full stack over the real database: internal controllers -> services -> mappers -> MySQL.
 * Relies on the five illustrative seed meals from V1 + V4 (public ids 1-4, see notes/agent/data-model.md).
 * Everything written here is rolled back at the end of each test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestUsers.class)
@Transactional
class InternalApiIntegrationTest {

    // A fresh account, so feedback and traces written here are isolated.
    private long user;

    @Autowired
    TestUsers users;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    FeedbackService feedbackService;

    @BeforeEach
    void createUser() {
        user = users.create();
    }

    private ResultActions search(String json) throws Exception {
        return mockMvc.perform(post("/internal/v1/meals/search").with(aiService()).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void budgetIsEnforcedInSqlOnRealSeedData() throws Exception {
        // the market fish has no known price, so it must not be in the list either
        search("{\"sourceMode\":\"PUBLIC\",\"maxPrice\":10}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(6))
                .andExpect(jsonPath("$.meals[*].name", containsInAnyOrder(
                        "Overnight Oats with Berries", "Greek Yogurt with Honey and Walnuts", "Lentil Soup with Flatbread",
                        "Egg and Avocado Toast", "Chickpea Spinach Curry with Rice", "Kimchi Fried Rice")))
                .andExpect(jsonPath("$.meals[*].price", everyItem(lessThanOrEqualTo(10.0))));
    }

    @Test
    void allergenFilterRemovesMealsThatContainThem() throws Exception {
        // the caesar salad contains fish, the pizza does not
        search("{\"sourceMode\":\"PUBLIC\",\"excludeAllergens\":[\"fish\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meals[?(@.name=='Grilled Chicken Caesar Salad')]").isEmpty())
                .andExpect(jsonPath("$.meals[?(@.name=='Margherita Pizza')]").isNotEmpty());
        // exactly the meals known to be free of milk: the allergens of the kimchi fried rice are unknown, so it is missing
        search("{\"sourceMode\":\"PUBLIC\",\"excludeAllergens\":[\"milk\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(7))
                .andExpect(jsonPath("$.meals[*].name", containsInAnyOrder(
                        "Lentil Soup with Flatbread", "Egg and Avocado Toast", "Chickpea Spinach Curry with Rice",
                        "Turkey and Quinoa Salad", "Chicken Noodle Soup, Vietnamese Style", "Shrimp Pad Thai",
                        "Teriyaki Salmon Rice Bowl")));
        // when nothing fits, the answer says so explicitly
        search("{\"sourceMode\":\"PUBLIC\",\"excludeAllergens\":[\"milk\"],\"maxPrice\":1}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void tagsBudgetAndAllergensCombine() throws Exception {
        search("{\"sourceMode\":\"PUBLIC\",\"healthGoal\":[\"High Protein\"],\"maxPrice\":15,\"excludeAllergens\":[\"shellfish\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meals[?(@.name=='Grilled Chicken Caesar Salad')].proteinG").value(38.0))
                .andExpect(jsonPath("$.meals[*].price", everyItem(lessThanOrEqualTo(15.0))))
                .andExpect(jsonPath("$.meals[?('shellfish' in @.allergens)]").isEmpty());
    }

    @Test
    void invalidInputsAreFourHundreds() throws Exception {
        search("{\"sourceMode\":\"PERSONAL\"}").andExpect(status().isBadRequest());
        search("{\"sourceMode\":\"PUBLIC\",\"excludeAllergens\":[\"peanut_butter\"]}").andExpect(status().isBadRequest());
        search("{\"sourceMode\":\"PUBLIC\",\"maxPrice\":-1}").andExpect(status().isBadRequest());
    }

    @Test
    void recentFeedbackIsNewestFirstAndSkipsDeletedMeals() throws Exception {
        feedbackService.save(user, new FeedbackRequest("sess_it", 2L, "dislike", 2, null));
        feedbackService.save(user, new FeedbackRequest("sess_it", 999_999_999L, "LIKE", 5, null)); // meal does not exist
        feedbackService.save(user, new FeedbackRequest("sess_it", 1L, "LIKE", 5, null));

        mockMvc.perform(get("/internal/v1/users/" + user + "/recent-feedback").with(aiService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.items[0].mealName").value("Grilled Chicken Caesar Salad"))
                .andExpect(jsonPath("$.items[0].action").value("LIKE"))
                .andExpect(jsonPath("$.items[1].mealName").value("Classic Cheeseburger with Fries"))
                .andExpect(jsonPath("$.items[1].action").value("DISLIKE"));

        mockMvc.perform(get("/internal/v1/users/" + user + "/recent-feedback?limit=0").with(aiService())).andExpect(status().isBadRequest());
    }

    @Test
    void traceCanBeWrittenReadBackAndNotDuplicated() throws Exception {
        String traceId = "trace_internal_it_" + UUID.randomUUID().toString().replace("-", "");
        String body = "{\"traceId\":\"" + traceId + "\",\"sessionId\":\"sess_it\",\"userId\":" + user
                + ",\"status\":\"SUCCESS\",\"durationMs\":42,\"events\":[{\"round\":1,\"tool\":\"search_meals\"},{\"round\":2}]}";

        mockMvc.perform(post("/internal/v1/traces").with(aiService()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventCount").value(2));

        // read back through the existing debug API the Trace page uses
        mockMvc.perform(get("/api/v1/debug/traces/" + traceId).header("Authorization", users.bearer(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventCount").value(2))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.traceJson", containsString("search_meals")));

        mockMvc.perform(post("/internal/v1/traces").with(aiService()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("already exists")));
    }
}
