package com.mealmind.mapper;

import com.mealmind.entity.AppUserRow;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** app_user on the real database: the V5 migration, the unique email and the reserved ids. Rolled back after each test. */
@SpringBootTest
@Transactional
class AppUserMapperIntegrationTest {

    @Autowired
    private AppUserMapper mapper;

    @Autowired
    private JdbcTemplate jdbc;

    private static AppUserRow row(String email) {
        AppUserRow row = new AppUserRow();
        row.setEmail(email);
        row.setPasswordHash("fake-hash");
        return row;
    }

    private static String uniqueEmail() {
        return "it-" + UUID.randomUUID() + "@example.com";
    }

    @Test
    void insertedUserCanBeReadBackByEmailAndById() {
        AppUserRow row = row(uniqueEmail());
        mapper.create(row);

        assertThat(row.getId()).isNotNull();
        AppUserRow byEmail = mapper.findByEmail(row.getEmail());
        assertThat(byEmail.getId()).isEqualTo(row.getId());
        assertThat(byEmail.getPasswordHash()).isEqualTo("fake-hash");
        assertThat(byEmail.getCreatedAt()).isNotNull();
        assertThat(byEmail.getUpdatedAt()).isNotNull();
        assertThat(mapper.findById(row.getId()).getEmail()).isEqualTo(row.getEmail());
    }

    @Test
    void theSameEmailCannotBeInsertedTwice() {
        AppUserRow row = row(uniqueEmail());
        mapper.create(row);

        assertThatThrownBy(() -> mapper.create(row(row.getEmail()))).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void legacyUserOneExistsWithoutAPasswordSoNobodyCanInheritItsData() {
        AppUserRow legacy = mapper.findById(1L);

        assertThat(legacy.getEmail()).isEqualTo("legacy-user-1@mealmind.invalid");
        assertThat(legacy.getPasswordHash()).isNull();

        AppUserRow registered = row(uniqueEmail());
        mapper.create(registered);
        assertThat(registered.getId()).isGreaterThan(1L);
    }

    /**
     * Runs the SELECT that feeds V5's INSERT against old-style data created here. Only the SELECT: inserting such large
     * ids would raise the table's AUTO_INCREMENT for good, because a rollback does not undo that counter.
     */
    @Test
    void theMigrationReservesEveryIdThatAlreadyOwnsData() throws Exception {
        long owner = 987_654_341L;
        long talker = 987_654_342L;
        long rater = 987_654_343L;
        long traced = 987_654_344L;
        jdbc.update("INSERT INTO meal_item (source_type, owner_user_id, name, meal_time, mood, scene, health_goal,"
                + " cuisine, taste, convenience) VALUES ('PERSONAL', ?, 'x', '[]','[]','[]','[]','[]','[]','[]')", owner);
        jdbc.update("INSERT INTO session_state (id, user_id, phase, slots, last_recommendations)"
                + " VALUES (?, ?, 'START', '{}', '[]')", "sess_v5_it", talker);
        jdbc.update("INSERT INTO recommend_feedback (user_id, session_id, action) VALUES (?, 's', 'LIKE')", rater);
        jdbc.update("INSERT INTO diet_request_trace (trace_id, session_id, user_id, status, trace_json)"
                + " VALUES ('trace_v5_it', 's', ?, 'SUCCESS', '[]')", traced);

        String migration;
        try (InputStream in = getClass().getResourceAsStream("/db/migration/V5__create_app_user.sql")) {
            migration = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String insert = migration.substring(migration.indexOf("INSERT INTO app_user"));
        Map<Long, String> reserved = new HashMap<>();
        jdbc.query(insert.substring(insert.indexOf("SELECT")).replace(";", ""),
                rs -> { reserved.put(rs.getLong(1), rs.getString(2)); });

        assertThat(reserved).containsKeys(1L, owner, talker, rater, traced)
                .containsEntry(talker, "legacy-user-987654342@mealmind.invalid");
    }
}
