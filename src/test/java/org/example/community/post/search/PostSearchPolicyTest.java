package org.example.community.post.search;

import org.example.community.global.exception.CustomException;
import org.example.community.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PostSearchPolicyTest {

    private final PostSearchPolicy one = new PostSearchPolicy(1);

    @Test
    void allWhitespaceMeansOrdinaryList() {
        assertEquals(List.of(), one.parse(null));
        assertEquals(List.of(), one.parse(" \t\n\u00a0\u3000"));
    }

    @Test
    void termsAreSeparatedByUnicodeWhitespaceAndEachIsRequired() {
        List<String> terms = one.parse(" 김민재\t수비\u00a0분석\u3000 ");
        assertEquals(List.of("김민재", "수비", "분석"), terms);
        assertEquals("+\"김민재\" +\"수비\" +\"분석\"", one.toBooleanQuery(terms));
    }

    @Test
    void onlyOneCharacterNgramConfigurationIsAllowed() {
        assertEquals(1, one.ngramTokenSize());
        for (int size : List.of(0, 2, 3)) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> new PostSearchPolicy(size));
            assertEquals("app.search.ngram-token-size must be 1", error.getMessage());
        }
    }

    @Test
    void oneRequiresTheSingleCharacterConditionToo() {
        assertEquals("+\"김민재\" +\"골\"", one.toBooleanQuery(one.parse("김민재 골")));
        assertEquals("+\"골\"", one.toBooleanQuery(one.parse("골")));
    }

    @Test
    void userOperatorsAndPunctuationAreRejectedNotInterpretedOrStripped() {
        for (String keyword : List.of("+김민재", "김민재 -수비", "\"김민재\"", "김민재*",
                "김민재@2", "김민재%", "김민재_수비", "김민재\\수비", "김민재'수비", "김민재 ⚽")) {
            CustomException error = assertThrows(CustomException.class, () -> one.parse(keyword));
            assertEquals(ErrorCode.SEARCH_UNSUPPORTED_CHARACTERS, error.getErrorCode());
        }
    }

    @Test
    void lettersAndNumbersIncludingSingleUnicodeLettersAreAccepted() {
        assertEquals("+\"김민재\" +\"A1\" +\"2026\"", one.toBooleanQuery(one.parse("김민재 A1 2026")));
        // This is one Unicode letter represented by two UTF-16 code units.
        assertEquals("+\"\uD801\uDC00\"", one.toBooleanQuery(one.parse("\uD801\uDC00")));
    }

    @Test
    void duplicateTermsDoNotChangeAndSemantics() {
        assertEquals("+\"김민재\" +\"수비\"", one.toBooleanQuery(one.parse("김민재 김민재 수비")));
    }

    @Test
    void invalidConfigurationAndQueriesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new PostSearchPolicy(3));
        assertThrows(IllegalArgumentException.class, () -> one.toBooleanQuery(List.of()));
        assertThrows(CustomException.class, () -> one.toBooleanQuery(List.of("김민재", "-수비")));
    }
}
