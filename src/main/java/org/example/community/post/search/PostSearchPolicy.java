package org.example.community.post.search;

import org.example.community.global.exception.CustomException;
import org.example.community.global.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
public class PostSearchPolicy {

    private static final Pattern WHITESPACE = Pattern.compile("\\p{IsWhite_Space}+");
    private static final Pattern SEARCH_TERM = Pattern.compile("[\\p{L}\\p{N}]+");

    private final int ngramTokenSize;

    public PostSearchPolicy(
            @Value("${app.search.ngram-token-size:1}") int ngramTokenSize
    ) {
        if (ngramTokenSize != 1) {
            throw new IllegalArgumentException("app.search.ngram-token-size must be 1");
        }
        this.ngramTokenSize = ngramTokenSize;
    }

    public int ngramTokenSize() {
        return ngramTokenSize;
    }

    public List<String> parse(String keyword) {
        if (keyword == null) {
            return List.of();
        }
        List<String> terms = Arrays.stream(WHITESPACE.split(keyword))
                .filter(term -> !term.isEmpty())
                .toList();
        terms.forEach(this::validateTerm);
        return terms;
    }

    public String toBooleanQuery(List<String> terms) {
        if (terms.isEmpty()) {
            throw new IllegalArgumentException("A fulltext search requires at least one term");
        }
        terms.forEach(this::validateTerm);
        // Each term is a required phrase. User-supplied operators are rejected, not stripped.
        return terms.stream().distinct()
                .map(term -> "+\"" + term + "\"")
                .collect(Collectors.joining(" "));
    }

    private void validateTerm(String term) {
        if (!SEARCH_TERM.matcher(term).matches()) {
            throw new CustomException(ErrorCode.SEARCH_UNSUPPORTED_CHARACTERS);
        }
    }
}
