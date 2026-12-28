package internship_registration.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** POST /api/admin/students/{studentId}/email (super admin): a message to one student. */
@Data
public class AdminStudentEmailRequest {

    @NotBlank(message = "Subject is required")
    @Size(max = 150, message = "Subject can be at most 150 characters")
    private String subject;

    @NotBlank(message = "Message is required")
    @Size(max = 5000, message = "Message can be at most 5000 characters")
    private String message;
}