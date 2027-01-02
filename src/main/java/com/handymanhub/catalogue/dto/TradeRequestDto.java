package com.handymanhub.catalogue.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.text.Normalizer;

/**
 * Sizes are the trades columns (V16); the code column is shorter than the pattern allows.
 * Spaces around and inside the names are tidied and the names put in NFC before they are
 * checked, so that what is checked is what is stored. An English name is in Latin letters;
 * a Hindi one has at least one Devanagari letter and may carry Latin ones, such as "AC".
 */
public record TradeRequestDto(
        @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,59}$") String code,
        @NotBlank @Size(min = 2, max = 100) @Pattern(regexp = "^[A-Za-z][A-Za-z0-9 &()/.,'-]*$") String nameEn,
        @NotBlank @Size(min = 2, max = 100)
        @Pattern(regexp = "^(?=.*[\\u0900-\\u097F])[\\u0900-\\u097F\\u200C\\u200DA-Za-z0-9 &()/.,'-]+$")
        String nameHi) {

    public TradeRequestDto {
        code = code == null ? null : code.strip();
        nameEn = tidy(nameEn);
        nameHi = tidy(nameHi);
    }

    private static String tidy(String name) {
        return name == null ? null : Normalizer.normalize(name, Normalizer.Form.NFC).strip().replaceAll("\\s+", " ");
    }
}
