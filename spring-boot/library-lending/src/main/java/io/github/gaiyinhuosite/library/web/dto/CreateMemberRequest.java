package io.github.gaiyinhuosite.library.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateMemberRequest(
        @NotBlank @Pattern(regexp = "[A-Z0-9]{4,16}", message = "memberNo must be 4 to 16 letters or digits")
                String memberNo,
        @NotBlank @Size(max = 40) String name,
        @Min(1) @Max(10) Integer maxLoans) {}
