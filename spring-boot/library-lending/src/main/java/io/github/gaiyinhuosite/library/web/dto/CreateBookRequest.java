package io.github.gaiyinhuosite.library.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateBookRequest(
        @NotBlank @Pattern(regexp = "\\d{10}|\\d{13}", message = "isbn must be 10 or 13 digits") String isbn,
        @NotBlank @Size(max = 120) String title,
        @NotBlank @Size(max = 80) String author,
        @Min(1) @Max(1000) int copies) {}
