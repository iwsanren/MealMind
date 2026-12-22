package com.mealmind.service.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mealmind.entity.SessionRow;
import com.mealmind.enums.SessionPhase;
import com.mealmind.enums.SourceMode;
import com.mealmind.exception.MealException;
import com.mealmind.mapper.SessionMapper;
import com.mealmind.model.PendingQuestion;
import com.mealmind.model.SessionState;
import com.mealmind.model.SlotBundle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SessionStateServiceTest {

    /**
     * Map-backed stand-in for the real MyBatis mapper. Avoids Mockito for a
     * 3-method interface, and a stateful fake fits a round-trip test (write,
     * then read back) better than a pile of when()/thenReturn() stubs.
     */
    private static class InMemorySessionMapper implements SessionMapper {
        private final Map<String, SessionRow> rows = new HashMap<>();

        @Override
        public int insert(SessionRow row) {
            rows.put(row.getId(), copyOf(row));
            return 1;
        }

        @Override
        public SessionRow findById(String id, Long userId) {
            SessionRow row = rows.get(id);
            return (row == null || !row.getUserId().equals(userId)) ? null : copyOf(row);
        }

        @Override
        public int update(SessionRow row) {
            SessionRow existing = rows.get(row.getId());
            if (existing == null || !existing.getUserId().equals(row.getUserId())) {
                return 0;
            }
            rows.put(row.getId(), copyOf(row));
            return 1;
        }

        // put a row directly, bypassing insert() - used to seed dirty/legacy data
        void seed(SessionRow row) {
            rows.put(row.getId(), copyOf(row));
        }

        private SessionRow copyOf(SessionRow source) {
            SessionRow copy = new SessionRow();
            copy.setId(source.getId());
            copy.setUserId(source.getUserId());
            copy.setPhase(source.getPhase());
            copy.setSlots(source.getSlots());
            copy.setLastRecommendations(source.getLastRecommendations());
            copy.setCreatedAt(source.getCreatedAt());
            copy.setUpdatedAt(source.getUpdatedAt());
            return copy;
        }
    }

    private final InMemorySessionMapper sessionMapper = new InMemorySessionMapper();
    private final SessionStateService sessionStateService = new SessionStateService(sessionMapper, new ObjectMapper());

    @Test
    void createProducesTheExpectedDefaults() {
        SessionState state = sessionStateService.create(42L, SourceMode.PERSONAL);

        assertThat(state.sessionId()).startsWith("sess_");
        assertThat(state.userId()).isEqualTo(42L);
        assertThat(state.phase()).isEqualTo(SessionPhase.START);
        assertThat(state.sourceMode()).isEqualTo(SourceMode.PERSONAL);
        assertThat(state.slots().isEmpty()).isTrue();
        assertThat(state.lastRecommendations()).isEmpty();
    }

    @Test
    void saveThenLoadOrCreateRoundTripsEveryField() {
        SessionState created = sessionStateService.create(7L, SourceMode.PUBLIC);

        SlotBundle updatedSlots = new SlotBundle(
                List.of("Dinner"), List.of("Happy"), List.of("Home"),
                List.of("Balanced"), List.of("Western"), List.of("Savory"), List.of("Quick"));
        SessionState updated = new SessionState(
                created.sessionId(), created.userId(), SessionPhase.RECOMMEND,
                created.sourceMode(), updatedSlots, List.of(101L, 102L), null);

        sessionStateService.save(updated);
        SessionState reloaded = sessionStateService.loadOrCreate(created.sessionId(), 7L, SourceMode.PUBLIC);

        assertThat(reloaded.sessionId()).isEqualTo(updated.sessionId());
        assertThat(reloaded.userId()).isEqualTo(updated.userId());
        assertThat(reloaded.phase()).isEqualTo(SessionPhase.RECOMMEND);
        assertThat(reloaded.sourceMode()).isEqualTo(SourceMode.PUBLIC);
        assertThat(reloaded.slots()).isEqualTo(updatedSlots);
        assertThat(reloaded.lastRecommendations()).containsExactly(101L, 102L);
    }

    @Test
    void dirtyPhaseTextFallsBackToStart() {
        SessionRow garbage = new SessionRow();
        garbage.setId("sess_garbage");
        garbage.setUserId(1L);
        garbage.setPhase("not_a_real_phase");
        garbage.setSlots("{}");
        garbage.setLastRecommendations("[]");
        garbage.setCreatedAt(LocalDateTime.now());
        garbage.setUpdatedAt(LocalDateTime.now());
        sessionMapper.seed(garbage);

        SessionState state = sessionStateService.loadOrCreate("sess_garbage", 1L, SourceMode.PUBLIC);

        assertThat(state.phase()).isEqualTo(SessionPhase.START);
    }

    @Test
    void findReturnsTheStoredSessionAndKeepsItsSourceMode() {
        SessionState created = sessionStateService.create(7L, SourceMode.PERSONAL);

        SessionState found = sessionStateService.find(created.sessionId(), 7L);

        assertThat(found.sessionId()).isEqualTo(created.sessionId());
        assertThat(found.sourceMode()).isEqualTo(SourceMode.PERSONAL);
    }

    @Test
    void findNeverCreatesAndDoesNotShowOtherUsersSessions() {
        SessionState created = sessionStateService.create(7L, SourceMode.PUBLIC);

        assertThatThrownBy(() -> sessionStateService.find("sess_missing", 7L))
                .isInstanceOf(MealException.class).hasMessageContaining("Session not found");
        assertThatThrownBy(() -> sessionStateService.find(created.sessionId(), 8L))   // right id, wrong user
                .isInstanceOf(MealException.class);
        assertThat(sessionMapper.findById("sess_missing", 7L)).isNull();               // and nothing was inserted
    }

    private void seedRow(String id, Long userId, String phase, String slots, String lastRecommendations) {
        SessionRow row = new SessionRow();
        row.setId(id);
        row.setUserId(userId);
        row.setPhase(phase);
        row.setSlots(slots);
        row.setLastRecommendations(lastRecommendations);
        sessionMapper.seed(row);
    }

    @Test
    void noSessionIdOrABlankOneStartsAFreshPersistedSession() {
        SessionState withNull = sessionStateService.loadOrCreate(null, 3L, SourceMode.PUBLIC);
        SessionState withBlank = sessionStateService.loadOrCreate("  ", 3L, SourceMode.PERSONAL);

        assertThat(withNull.sessionId()).startsWith("sess_");
        assertThat(withBlank.sessionId()).startsWith("sess_").isNotEqualTo(withNull.sessionId());
        assertThat(withBlank.sourceMode()).isEqualTo(SourceMode.PERSONAL);
        // both really were written, so the next turn can find them
        assertThat(sessionMapper.findById(withNull.sessionId(), 3L)).isNotNull();
        assertThat(sessionMapper.findById(withBlank.sessionId(), 3L)).isNotNull();
    }

    @Test
    void anUnknownSessionIdIsCreatedUnderThatSameIdForThatUser() {
        SessionState state = sessionStateService.loadOrCreate("sess_picked_by_caller", 3L, SourceMode.PUBLIC);

        assertThat(state.sessionId()).isEqualTo("sess_picked_by_caller");
        assertThat(state.phase()).isEqualTo(SessionPhase.START);
        assertThat(sessionMapper.findById("sess_picked_by_caller", 3L)).isNotNull();
        assertThat(sessionMapper.findById("sess_picked_by_caller", 4L)).isNull();
    }

    @Test
    void savingASessionThatDoesNotExistForThisUserFails() {
        SessionState ghost = SessionState.fresh("sess_ghost", 3L, SourceMode.PUBLIC);
        SessionState someoneElses = SessionState.fresh(
                sessionStateService.create(3L, SourceMode.PUBLIC).sessionId(), 4L, SourceMode.PUBLIC);

        assertThatThrownBy(() -> sessionStateService.save(ghost))
                .isInstanceOf(MealException.class).hasMessageContaining("save failed");
        assertThatThrownBy(() -> sessionStateService.save(someoneElses))   // right id, wrong user
                .isInstanceOf(MealException.class);
    }

    @Test
    void aRowWithNoPhaseSlotsOrRecommendationsLoadsAsAnEmptyStartSession() {
        seedRow("sess_empty", 1L, null, null, null);
        seedRow("sess_blank", 1L, "START", "  ", " ");

        for (String id : List.of("sess_empty", "sess_blank")) {
            SessionState state = sessionStateService.loadOrCreate(id, 1L, SourceMode.PUBLIC);

            assertThat(state.phase()).isEqualTo(SessionPhase.START);
            assertThat(state.slots().isEmpty()).isTrue();
            assertThat(state.lastRecommendations()).isEmpty();
        }
    }

    @Test
    void theSavedSourceModeWinsOverTheRequestOne() {
        SessionState created = sessionStateService.create(1L, SourceMode.PERSONAL);

        SessionState loaded = sessionStateService.loadOrCreate(created.sessionId(), 1L, SourceMode.PUBLIC);

        assertThat(loaded.sourceMode()).isEqualTo(SourceMode.PERSONAL);
    }

    @Test
    void aMissingOrUnknownSavedSourceModeFallsBackToTheRequestOne() {
        seedRow("sess_nometa", 1L, "START", "{}", "[]");
        seedRow("sess_dirty", 1L, "START", "{\"_meta\":{\"sourceMode\":\"MOON\"}}", "[]");
        seedRow("sess_blankmode", 1L, "START", "{\"_meta\":{\"sourceMode\":\" \"}}", "[]");

        for (String id : List.of("sess_nometa", "sess_dirty", "sess_blankmode")) {
            assertThat(sessionStateService.loadOrCreate(id, 1L, SourceMode.PERSONAL).sourceMode())
                    .as(id).isEqualTo(SourceMode.PERSONAL);
        }
    }

    @Test
    void aStateWithoutSourceModeOrRecommendationsIsStoredWithoutFailing() {
        SessionState created = sessionStateService.create(1L, SourceMode.PUBLIC);
        SessionState bare = new SessionState(created.sessionId(), 1L, SessionPhase.START, null,
                SlotBundle.empty(), null, null);

        sessionStateService.save(bare);

        assertThat(sessionMapper.rows.get(created.sessionId()).getLastRecommendations()).isEqualTo("[]");
        SessionState reloaded = sessionStateService.loadOrCreate(created.sessionId(), 1L, SourceMode.PERSONAL);
        assertThat(reloaded.sourceMode()).isEqualTo(SourceMode.PERSONAL);   // nothing saved -> request mode
        assertThat(reloaded.lastRecommendations()).isEmpty();
    }

    @Test
    void theAgentsQuestionIsStoredWithTheSessionAndReadBack() {
        SessionState created = sessionStateService.create(1L, SourceMode.PUBLIC);
        PendingQuestion question = new PendingQuestion("run_1", new BigDecimal("3.50"), List.of("milk"), true, true);

        sessionStateService.save(new SessionState(created.sessionId(), 1L, SessionPhase.CLARIFY, SourceMode.PUBLIC,
                SlotBundle.empty(), List.of(), question));

        PendingQuestion reloaded = sessionStateService.find(created.sessionId(), 1L).question();
        assertThat(reloaded.threadId()).isEqualTo("run_1");
        assertThat(reloaded.maxPrice()).isEqualByComparingTo("3.50");
        assertThat(reloaded.excludeAllergens()).containsExactly("milk");
        assertThat(reloaded.unresolvedAllergy()).isTrue();
        assertThat(reloaded.open()).isTrue();
    }

    @Test
    void withoutAQuestionTheStoredJsonIsTheSameAsBefore() {
        SessionState created = sessionStateService.create(1L, SourceMode.PUBLIC);

        assertThat(created.question()).isNull();
        assertThat(sessionMapper.rows.get(created.sessionId()).getSlots()).endsWith("\"_meta\":{\"sourceMode\":\"PUBLIC\"}}");
        assertThat(sessionStateService.find(created.sessionId(), 1L).question()).isNull();
    }

    @Test
    void anUnreadableQuestionCountsAsNone() {
        SessionState created = sessionStateService.create(1L, SourceMode.PUBLIC);
        SessionRow row = sessionMapper.findById(created.sessionId(), 1L);
        row.setSlots("{\"_meta\":{\"sourceMode\":\"PUBLIC\",\"question\":{\"threadId\":[1],\"maxPrice\":\"a lot\"}}}");
        sessionMapper.seed(row);

        SessionState reloaded = sessionStateService.find(created.sessionId(), 1L);

        assertThat(reloaded.question()).isNull();
        assertThat(reloaded.sourceMode()).isEqualTo(SourceMode.PUBLIC);
    }
}
