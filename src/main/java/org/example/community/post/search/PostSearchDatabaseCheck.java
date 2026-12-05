package org.example.community.post.search;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Profile("search")
@RequiredArgsConstructor
public class PostSearchDatabaseCheck implements ApplicationRunner {

    private final PostSearchPolicy policy;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        Integer actualTokenSize = jdbcTemplate.queryForObject("SELECT @@ngram_token_size", Integer.class);
        if (actualTokenSize == null || actualTokenSize != policy.ngramTokenSize()) {
            throw new IllegalStateException("Search ngram size does not match MySQL. "
                    + "Update the server setting, rebuild the FULLTEXT index, then restart the backend.");
        }
        Integer stopwords = jdbcTemplate.queryForObject("SELECT @@GLOBAL.innodb_ft_enable_stopword", Integer.class);
        if (stopwords == null || stopwords != 0) {
            throw new IllegalStateException("The search comparison requires innodb_ft_enable_stopword=OFF.");
        }
        List<String> columns = jdbcTemplate.queryForList("""
                SELECT COLUMN_NAME FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'posts'
                  AND INDEX_NAME = 'idx_posts_search' AND INDEX_TYPE = 'FULLTEXT'
                ORDER BY SEQ_IN_INDEX
                """, String.class);
        if (!columns.equals(List.of("title", "content"))) {
            throw new IllegalStateException("FULLTEXT idx_posts_search(title, content) is required.");
        }
    }
}
