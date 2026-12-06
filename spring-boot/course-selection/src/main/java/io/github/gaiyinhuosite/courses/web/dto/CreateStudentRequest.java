package io.github.gaiyinhuosite.courses.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateStudentRequest(
        @NotBlank @Pattern(regexp = "\\d{8,12}", message = "studentNo must be 8 to 12 digits") String studentNo,
        @NotBlank(message = "name is required") @Size(max = 40) String name,
        @Min(1) @Max(40) Integer maxCredits) {
}
