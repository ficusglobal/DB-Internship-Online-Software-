package internship_registration.dto;

import lombok.Data;


@Data
public class StudentListFilter {
    private Integer universityId;
    private Integer collegeId;
    private Integer courseId;
    private Integer batchId;
    // major_subjects.id (same list as GET /api/public/master/major-subjects)
    private Integer majorSubjectId;
    // Registration date range, both days included (India time): ?fromDate=2026-11-01&toDate=2026-11-30
    // Either one alone also works (from that day on / up to that day).
    @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
    private java.time.LocalDate fromDate;
    @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
    private java.time.LocalDate toDate;
    private String status;
    private String name;
    private String email;
    private String mobile;
    private String search;
    private String registeredBy;
    private String cyberCafeId;
    private String cyberCafeName;
    private int page = 0;
    private int size = 20;
}