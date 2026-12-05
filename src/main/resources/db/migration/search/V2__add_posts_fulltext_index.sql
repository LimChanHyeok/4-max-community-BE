-- Disable stopwords in the session that creates the single-character ngram index.
SET SESSION innodb_ft_enable_stopword = OFF;

ALTER TABLE posts
    ADD FULLTEXT INDEX idx_posts_search (title, content) WITH PARSER ngram;
