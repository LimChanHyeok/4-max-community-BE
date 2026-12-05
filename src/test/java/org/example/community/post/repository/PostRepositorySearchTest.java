package org.example.community.post.repository;

import org.example.community.post.search.PostSearchPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PostRepositorySearchTest {

    @Test
    void fulltextBindsRequiredPhrasesAndKeepsCursorAndDescendingLimit() {
        RecordingJdbcTemplate jdbc = new RecordingJdbcTemplate();
        PostRepositoryImpl repository = new PostRepositoryImpl(null, jdbc, new PostSearchPolicy(1));
        repository.findPostsByCursor(99992L, 6, List.of("김민재", "수비"));

        assertTrue(jdbc.sql.contains("MATCH(p.title, p.content) AGAINST (:searchQuery IN BOOLEAN MODE)"));
        assertFalse(jdbc.sql.contains("LIKE"));
        assertFalse(jdbc.sql.contains("FORCE INDEX"));
        assertFalse(jdbc.sql.contains("김민재"));
        assertTrue(jdbc.sql.contains("p.id < :cursor"));
        assertTrue(jdbc.sql.endsWith("ORDER BY p.id DESC LIMIT :limit"));
        assertEquals("+\"김민재\" +\"수비\"", jdbc.parameters.getValue("searchQuery"));
        assertEquals(99992L, jdbc.parameters.getValue("cursor"));
        assertEquals(6, jdbc.parameters.getValue("limit"));
    }

    @Test
    void firstPageDoesNotInventACursorOrSilentlyDropOneCharacterTerms() {
        RecordingJdbcTemplate jdbc = new RecordingJdbcTemplate();
        PostRepositoryImpl repository = new PostRepositoryImpl(null, jdbc, new PostSearchPolicy(1));
        repository.findPostsByCursor(null, 6, List.of("김민재", "골"));

        assertFalse(jdbc.sql.contains("p.id <"));
        assertFalse(jdbc.parameters.hasValue("cursor"));
        assertEquals("+\"김민재\" +\"골\"", jdbc.parameters.getValue("searchQuery"));
    }

    private static class RecordingJdbcTemplate extends NamedParameterJdbcTemplate {
        String sql;
        SqlParameterSource parameters;

        RecordingJdbcTemplate() {
            super(new JdbcTemplate());
        }

        @Override
        public <T> List<T> query(String sql, SqlParameterSource parameters, RowMapper<T> mapper) {
            this.sql = sql;
            this.parameters = parameters;
            return List.of();
        }
    }
}
