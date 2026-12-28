package internship_registration.dto;

import lombok.Data;

@Data
public class CollegeRequest {
    private Integer universityId;
    private Integer districtId;
    private String name;
    private String code;
    private String addressLine1;
    private String city;
    private String state;
    private String pincode;
    private Boolean active;

    // Fee for students of this college (every course and batch); empty = the normal batch fee
    @jakarta.validation.constraints.DecimalMin(value = "1", message = "College fee must be at least 1")
    @jakarta.validation.constraints.Digits(integer = 8, fraction = 2, message = "College fee is too large")
    private java.math.BigDecimal specialFee;

    // Update only: true removes the college fee (students go back to the batch fee)
    private Boolean clearSpecialFee;
}