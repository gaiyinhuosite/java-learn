package io.github.gaiyinhuosite.courses.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateCourseRequest(
        @NotBlank @Pattern(regexp = "[A-Z]{2,8}[0-9]{3}", message = "code must look like CS101") String code,
        @NotBlank @Size(max = 80) String title,
        @Min(1) @Max(8) int credits,
        @Min(1) @Max(500) int capacity,
        @NotBlank @Pattern(regexp = "(MON|TUE|WED|THU|FRI)-([1-9]|1[0-2])", message = "timeSlot must look like MON-1")
        String timeSlot) {
}
