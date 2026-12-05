package org.example.community.post.search;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PostSearchDatabaseCheckTest {

    @Test
    void rejectsAppAndServerTokenSizeMismatch() {
        SettingsJdbc jdbc = new SettingsJdbc(2, 0, List.of("title", "content"));
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> new PostSearchDatabaseCheck(new PostSearchPolicy(1), jdbc).run(null));
        assertTrue(error.getMessage().contains("does not match MySQL"));
    }

    @Test
    void rejectsStopwordsEnabledForTheComparison() {
        SettingsJdbc jdbc = new SettingsJdbc(1, 1, List.of("title", "content"));
        assertThrows(IllegalStateException.class,
                () -> new PostSearchDatabaseCheck(new PostSearchPolicy(1), jdbc).run(null));
    }

    @Test
    void requiresTheExpectedIndexColumns() {
        for (List<String> columns : List.of(List.<String>of(), List.of("title"), List.of("content", "title"))) {
            SettingsJdbc jdbc = new SettingsJdbc(1, 0, columns);
            IllegalStateException error = assertThrows(IllegalStateException.class,
                    () -> new PostSearchDatabaseCheck(new PostSearchPolicy(1), jdbc).run(null));
            assertTrue(error.getMessage().contains("idx_posts_search"));
        }
    }

    @Test
    void acceptsMatchingOneCharacterConfiguration() {
        SettingsJdbc jdbc = new SettingsJdbc(1, 0, List.of("title", "content"));
        new PostSearchDatabaseCheck(new PostSearchPolicy(1), jdbc).run(null);
        assertEquals(3, jdbc.calls);
    }

    private static class SettingsJdbc extends JdbcTemplate {
        private final int size;
        private final int stopwords;
        private final List<String> columns;
        int calls;

        SettingsJdbc(int size, int stopwords, List<String> columns) {
            this.size = size;
            this.stopwords = stopwords;
            this.columns = columns;
        }

        @Override
        public <T> T queryForObject(String sql, Class<T> type) {
            calls++;
            return type.cast(sql.equals("SELECT @@ngram_token_size") ? size : stopwords);
        }

        @Override
        public <T> List<T> queryForList(String sql, Class<T> type) {
            calls++;
            return columns.stream().map(type::cast).toList();
        }
    }
}
