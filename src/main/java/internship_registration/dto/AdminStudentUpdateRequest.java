package internship_registration.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * PATCH /api/admin/students/{studentId} (super admin). Partial update: only the fields you send change;
 * a field left out (or null) keeps its current value.
 * fatherName: send "" (empty) to remove it.
 */
@Data
public class AdminStudentUpdateRequest {

    @Size(max = 150, message = "Full name can be at most 150 characters")
    private String fullName;

    @Size(max = 150, message = "Father's name can be at most 150 characters")
    private String fatherName;

    @Pattern(regexp = "^[6-9][0-9]{9}$", message = "Enter a valid 10-digit mobile number starting with 6, 7, 8 or 9")
    private String mobileNo;

    // major_subjects.id (same list as GET /api/public/master/major-subjects)
    private Integer majorSubjectId;
}