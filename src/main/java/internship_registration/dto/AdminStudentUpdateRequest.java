package internship_registration.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * PATCH /api/admin/students/{studentId} (super admin). Partial update: only the fields you send change;
 * a field left out (or null) keeps its current value.
 * fatherName / collegeRollNumber: send "" (empty) to remove it.
 */
@Data
public class AdminStudentUpdateRequest {

    @Size(max = 150, message = "Full name can be at most 150 characters")
    private String fullName;

    @Size(max = 150, message = "Father's name can be at most 150 characters")
    private String fatherName;

    @Pattern(regexp = "^[6-9][0-9]{9}$", message = "Enter a valid 10-digit mobile number starting with 6, 7, 8 or 9")
    private String mobileNo;

    // Corrects a wrongly typed email: must not belong to another account; saved in lower case
    @jakarta.validation.constraints.Email(message = "Please enter a valid email address")
    @jakarta.validation.constraints.Size(max = 150, message = "Email can be at most 150 characters")
    private String email;

    // major_subjects.id (same list as GET /api/public/master/major-subjects)
    private Integer majorSubjectId;

    // College roll no.: digits only, unique inside the student's college; send "" to remove it
    @Pattern(regexp = "^$|^[0-9]{1,20}$", message = "College roll number must contain digits only")
    private String collegeRollNumber;

    // Registration date of the student's internship registration: inside the batch's registration
    // dates and not in the future
    private java.time.LocalDate registrationDate;
}