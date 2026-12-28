package internship_registration.service;

import internship_registration.dto.*;
import internship_registration.entity.*;
import internship_registration.exception.DuplicateResourceException;
import internship_registration.exception.ResourceInUseException;
import internship_registration.repository.*;
import internship_registration.util.Alphabetical;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;

@Service
@RequiredArgsConstructor
public class MasterDataService {

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    private final UniversityRepository universityRepository;
    private final DistrictRepository districtRepository;
    private final CollegeRepository collegeRepository;
    private final InternshipCourseRepository courseRepository;
    private final InternshipBatchRepository batchRepository;
    private final StudentRepository studentRepository;
    private final InternshipRegistrationRepository registrationRepository;
    private final WhatsappGroupRepository whatsappGroupRepository;
    private final BatchRegistrationRules batchRegistrationRules;

    // =====================================================================
    // PUBLIC GET METHODS (dropdowns)
    // =====================================================================
    public List<University> getActiveUniversities() {
        return Alphabetical.sort(universityRepository.findAllByIsActiveTrue(), University::getName);
    }

    public List<District> getAllDistricts() {
        return Alphabetical.sort(districtRepository.findAll(), District::getName);
    }

    public List<College> getCollegesForDropdown(Integer universityId, Integer districtId, String search) {
        String query = normalizeForSearch(search);
        if (universityId == null && districtId == null && query.isEmpty()) {
            throw new IllegalArgumentException("Send universityId and districtId, or a search text");
        }
        if (query.isEmpty()) {
            if (universityId == null || districtId == null) {
                throw new IllegalArgumentException("Send both universityId and districtId, or a search text");
            }
            return Alphabetical.sort(collegeRepository.findByUniversityIdAndDistrictIdAndIsActiveTrue(universityId, districtId), College::getName);
        }
        // Active colleges, optionally inside one university / district, whose name, code or town contains the text
        List<College> matches = collegeRepository.findByIsActiveTrue().stream()
                .filter(c -> universityId == null || (c.getUniversity() != null && universityId.equals(c.getUniversity().getId())))
                .filter(c -> districtId == null || (c.getDistrict() != null && districtId.equals(c.getDistrict().getId())))
                .filter(c -> normalizeForSearch(c.getName()).contains(query)
                        || normalizeForSearch(c.getCode()).contains(query)
                        || normalizeForSearch(c.getCity()).contains(query))
                .toList();
        return Alphabetical.sort(matches, College::getName);
    }

    // Lower case, letters and digits only: "S. K. College" -> "skcollege", so typing "sk college" matches
    private static String normalizeForSearch(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    public List<InternshipCourse> getActiveCourses() {
        return Alphabetical.sort(courseRepository.findAllByIsActiveTrue(), InternshipCourse::getName);
    }

    private static void checkCollegeFee(BigDecimal fee) {
        if (fee != null && (fee.signum() <= 0 || fee.scale() > 2 || fee.precision() - fee.scale() > 8)) {
            throw new IllegalArgumentException("College fee must be a positive amount in rupees (up to 2 decimals)");
        }
    }

    public List<InternshipBatch> getActiveBatchesForCourse(Integer courseId, Integer collegeId) {
        // Registration dropdown: only batches a student can join right now (active, OPEN, inside the
        // registration dates, not full). The same rules are checked again, with a lock, when the form is submitted.
        List<InternshipBatch> open = batchRepository.findByCourseIdAndIsActiveTrue(courseId).stream()
                .filter(batchRegistrationRules::isOpenForRegistration)
                .toList();
        // With a college that has its own fee, every batch shows that fee (copies are changed, never the saved batch)
        if (collegeId != null) {
            BigDecimal collegeFee = collegeRepository.findById(collegeId).map(College::getSpecialFee).orElse(null);
            if (collegeFee != null) {
                open.forEach(entityManager::detach);
                open.forEach(b -> b.setFee(collegeFee));
            }
        }
        return Alphabetical.sort(open, InternshipBatch::getBatchName);
    }

    // =====================================================================
    // UNIVERSITY
    // =====================================================================
    public List<University> getAllUniversities() {
        return Alphabetical.sort(universityRepository.findAll(), University::getName);
    }

    public University getUniversity(Integer id) {
        return findUniversity(id);
    }

    public University createUniversity(UniversityRequest request) {
        String name = requireText(request.getName(), "University name");
        String code = requireText(request.getCode(), "University code");

        if (universityRepository.existsByNameIgnoreCase(name)) {
            throw new DuplicateResourceException("University already exists: " + name);
        }
        if (universityRepository.existsByCodeIgnoreCase(code)) {
            throw new DuplicateResourceException("A university with code '" + code + "' already exists");
        }

        University university = University.builder()
                .name(name)
                .code(code)
                .isActive(true)
                .build();
        return universityRepository.save(university);
    }

    @Transactional
    public University updateUniversity(Integer id, UniversityRequest request) {
        University university = findUniversity(id);

        if (request.getName() != null) {
            String name = requireText(request.getName(), "University name");
            if (universityRepository.existsByNameIgnoreCaseAndIdNot(name, id)) {
                throw new DuplicateResourceException("University already exists: " + name);
            }
            university.setName(name);
        }
        if (request.getCode() != null) {
            String code = requireText(request.getCode(), "University code");
            if (universityRepository.existsByCodeIgnoreCaseAndIdNot(code, id)) {
                throw new DuplicateResourceException("A university with code '" + code + "' already exists");
            }
            university.setCode(code);
        }
        if (request.getActive() != null) {
            university.setActive(request.getActive());
        }
        return universityRepository.save(university);
    }

    @Transactional
    public void deleteUniversity(Integer id) {
        University university = findUniversity(id);
        long colleges = collegeRepository.countByUniversityId(id);
        if (colleges > 0) {
            throw inUse("university", colleges + " college(s)", true);
        }
        universityRepository.delete(university);
    }

    // =====================================================================
    // DISTRICT
    // =====================================================================
    public District getDistrict(Integer id) {
        return findDistrict(id);
    }

    public District createDistrict(DistrictRequest request) {
        String name = requireText(request.getName(), "District name");

        if (districtRepository.existsByNameIgnoreCase(name)) {
            throw new DuplicateResourceException("District already exists: " + name);
        }

        District district = District.builder()
                .name(name)
                .build();
        return districtRepository.save(district);
    }

    @Transactional
    public District updateDistrict(Integer id, DistrictRequest request) {
        District district = findDistrict(id);

        if (request.getName() != null) {
            String name = requireText(request.getName(), "District name");
            if (districtRepository.existsByNameIgnoreCaseAndIdNot(name, id)) {
                throw new DuplicateResourceException("District already exists: " + name);
            }
            district.setName(name);
        }
        return districtRepository.save(district);
    }

    @Transactional
    public void deleteDistrict(Integer id) {
        District district = findDistrict(id);
        long colleges = collegeRepository.countByDistrictId(id);
        if (colleges > 0) {
            throw inUse("district", colleges + " college(s)", false);
        }
        districtRepository.delete(district);
    }

    // =====================================================================
    // COLLEGE
    // =====================================================================
    public List<College> getAllColleges(Integer universityId, Integer districtId) {
        List<College> colleges;
        if (universityId != null && districtId != null) {
            colleges = collegeRepository.findByUniversityIdAndDistrictId(universityId, districtId);
        } else if (universityId != null) {
            colleges = collegeRepository.findByUniversityId(universityId);
        } else if (districtId != null) {
            colleges = collegeRepository.findByDistrictId(districtId);
        } else {
            colleges = collegeRepository.findAll();
        }
        return Alphabetical.sort(colleges, College::getName);
    }

    public College getCollege(Integer id) {
        return findCollege(id);
    }

    public College createCollege(CollegeRequest request) {
        University university = universityRepository.findById(request.getUniversityId())
                .orElseThrow(() -> new RuntimeException("University not found"));
        District district = districtRepository.findById(request.getDistrictId())
                .orElseThrow(() -> new RuntimeException("District not found"));

        String name = requireText(request.getName(), "College name");
        // A blank code is stored as NULL (several colleges may have no code yet, but codes can't repeat)
        String code = normalizeCode(request.getCode());

        if (collegeRepository.existsByUniversityIdAndDistrictIdAndNameIgnoreCase(
                university.getId(), district.getId(), name)) {
            throw new DuplicateResourceException("College already exists in this university and district: " + name);
        }
        if (code != null && collegeRepository.existsByCodeIgnoreCase(code)) {
            throw new DuplicateResourceException("A college with code '" + code + "' already exists");
        }

        checkCollegeFee(request.getSpecialFee());
        College college = College.builder()
                .university(university)
                .district(district)
                .name(name)
                .code(code)
                .addressLine1(request.getAddressLine1())
                .city(request.getCity())
                .state(request.getState())
                .pincode(request.getPincode())
                .specialFee(request.getSpecialFee())
                .isActive(true)
                .build();
        return collegeRepository.save(college);
    }

    @Transactional
    public College updateCollege(Integer id, CollegeRequest request) {
        College college = findCollege(id);

        University university = college.getUniversity();
        District district = college.getDistrict();
        if (request.getUniversityId() != null) {
            university = findUniversity(request.getUniversityId());
        }
        if (request.getDistrictId() != null) {
            district = findDistrict(request.getDistrictId());
        }

        String name = request.getName() != null
                ? requireText(request.getName(), "College name")
                : college.getName();

        if (collegeRepository.existsByUniversityIdAndDistrictIdAndNameIgnoreCaseAndIdNot(
                university.getId(), district.getId(), name, id)) {
            throw new DuplicateResourceException("College already exists in this university and district: " + name);
        }

        if (request.getCode() != null) {
            String code = normalizeCode(request.getCode());
            if (code != null && collegeRepository.existsByCodeIgnoreCaseAndIdNot(code, id)) {
                throw new DuplicateResourceException("A college with code '" + code + "' already exists");
            }
            college.setCode(code);
        }

        college.setUniversity(university);
        college.setDistrict(district);
        college.setName(name);

        // College fee: a new amount, or clearSpecialFee=true to go back to the batch fee
        if (Boolean.TRUE.equals(request.getClearSpecialFee())) {
            college.setSpecialFee(null);
        } else if (request.getSpecialFee() != null) {
            checkCollegeFee(request.getSpecialFee());
            college.setSpecialFee(request.getSpecialFee());
        }
        if (request.getAddressLine1() != null) college.setAddressLine1(request.getAddressLine1());
        if (request.getCity() != null) college.setCity(request.getCity());
        if (request.getState() != null) college.setState(request.getState());
        if (request.getPincode() != null) college.setPincode(request.getPincode());
        if (request.getActive() != null) college.setActive(request.getActive());

        return collegeRepository.save(college);
    }

    @Transactional
    public void deleteCollege(Integer id) {
        College college = findCollege(id);

        long students = studentRepository.countByCollegeId(id);
        if (students > 0) {
            throw inUse("college", students + " student(s)", true);
        }
        long groups = whatsappGroupRepository.countByCollegeId(id);
        if (groups > 0) {
            throw inUse("college", groups + " WhatsApp group(s)", true);
        }
        collegeRepository.delete(college);
    }

    // =====================================================================
    // COURSE
    // =====================================================================
    public List<InternshipCourse> getAllCourses() {
        return Alphabetical.sort(courseRepository.findAll(), InternshipCourse::getName);
    }

    public InternshipCourse getCourse(Integer id) {
        return findCourse(id);
    }

    public InternshipCourse createCourse(CourseRequest request) {
        String name = requireText(request.getName(), "Course name");
        String code = requireText(request.getCode(), "Course code");

        int theory = nonNegative(request.getTheoryDurationHours(), "Theory hours");
        int practical = nonNegative(request.getPracticalDurationHours(), "Practical hours");
        int report = nonNegative(request.getReportPreparationHours(), "Report preparation hours");
        int total = request.getTotalDurationHours() != null
                ? nonNegative(request.getTotalDurationHours(), "Total hours")
                : theory + practical + report;

        InternshipCourse course = InternshipCourse.builder()
                .name(name)
                .code(code)
                .description(request.getDescription())
                .theoryDurationHours(theory)
                .practicalDurationHours(practical)
                .reportPreparationHours(report)
                .totalDurationHours(total)
                .isActive(true)
                .build();
        return courseRepository.save(course);
    }

    @Transactional
    public InternshipCourse updateCourse(Integer id, CourseRequest request) {
        InternshipCourse course = findCourse(id);

        if (request.getName() != null) course.setName(requireText(request.getName(), "Course name"));
        if (request.getCode() != null) course.setCode(requireText(request.getCode(), "Course code"));
        if (request.getDescription() != null) course.setDescription(request.getDescription());

        boolean hoursChanged = false;
        if (request.getTheoryDurationHours() != null) {
            course.setTheoryDurationHours(nonNegative(request.getTheoryDurationHours(), "Theory hours"));
            hoursChanged = true;
        }
        if (request.getPracticalDurationHours() != null) {
            course.setPracticalDurationHours(nonNegative(request.getPracticalDurationHours(), "Practical hours"));
            hoursChanged = true;
        }
        if (request.getReportPreparationHours() != null) {
            course.setReportPreparationHours(
                    nonNegative(request.getReportPreparationHours(), "Report preparation hours"));
            hoursChanged = true;
        }
        if (request.getTotalDurationHours() != null) {
            course.setTotalDurationHours(nonNegative(request.getTotalDurationHours(), "Total hours"));
        } else if (hoursChanged) {
            // Total not sent: keep it equal to the sum of the three parts
            course.setTotalDurationHours(course.getTheoryDurationHours()
                    + course.getPracticalDurationHours()
                    + course.getReportPreparationHours());
        }

        if (request.getIsActive() != null) course.setIsActive(request.getIsActive());

        return courseRepository.save(course);
    }

    @Transactional
    public void deleteCourse(Integer id) {
        InternshipCourse course = findCourse(id);
        long batches = batchRepository.countByCourseId(id);
        if (batches > 0) {
            throw inUse("course", batches + " batch(es)", true);
        }
        courseRepository.delete(course);
    }

    // =====================================================================
    // BATCH
    // =====================================================================
    public List<InternshipBatch> getAllBatches(Integer courseId) {
        List<InternshipBatch> batches = courseId != null ? batchRepository.findByCourseId(courseId) : batchRepository.findAll();
        return Alphabetical.sort(batches, InternshipBatch::getBatchName);
    }

    public InternshipBatch getBatch(Integer id) {
        return findBatch(id);
    }

    public InternshipBatch createBatch(BatchRequest request) {

        if (request.getStartDate() == null || request.getEndDate() == null) {
            throw new IllegalArgumentException("Start date and end date are required");
        }
        if (request.getEndDate().isBefore(request.getStartDate())) {
            throw new IllegalArgumentException("End date cannot be before the start date");
        }
        if (request.getFee() == null || request.getFee().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Fee must be greater than zero");
        }
        if (request.getMaxStudents() != null && request.getMaxStudents() < 1) {
            throw new IllegalArgumentException("Maximum students must be at least 1");
        }
        checkRegistrationWindow(request.getRegistrationStartDate(), request.getRegistrationEndDate());
        checkClassTime(request.getClassStartTime(), request.getClassEndTime());

        InternshipCourse course = courseRepository.findById(request.getCourseId())
                .orElseThrow(() -> new IllegalArgumentException("Course not found"));

        // One batch name per course: "Winter 2026" and "winter 2026 " are the same batch (HTTP 409)
        String batchName = requireText(request.getBatchName(), "Batch name");
        if (batchRepository.existsByCourseIdAndBatchNameIgnoreCase(course.getId(), batchName)) {
            throw duplicateBatch(batchName, course);
        }

        InternshipBatch batch = InternshipBatch.builder()
                .course(course)
                .batchName(batchName)
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .fee(request.getFee())
                .maxStudents(request.getMaxStudents())
                .registrationStartDate(request.getRegistrationStartDate())
                .registrationEndDate(request.getRegistrationEndDate())
                .classStartTime(withoutSeconds(request.getClassStartTime()))
                .classEndTime(withoutSeconds(request.getClassEndTime()))
                .supervisorName(cleanName(request.getSupervisorName()))
                .status(BatchRegistrationRules.OPEN_STATUS)
                .isActive(true)
                .build();

        return batchRepository.save(batch);
    }

    @Transactional
    public InternshipBatch updateBatch(Integer id, BatchUpdateRequest request) {
        InternshipBatch batch = findBatch(id);

        if (request.getCourseId() != null && !request.getCourseId().equals(batch.getCourse().getId())) {
            long registrations = registrationRepository.countByBatchId(id);
            if (registrations > 0) {
                throw new ResourceInUseException("Cannot move this batch to another course because it already has "
                        + registrations + " registration(s).");
            }
            batch.setCourse(findCourse(request.getCourseId()));
        }

        if (request.getBatchName() != null) batch.setBatchName(requireText(request.getBatchName(), "Batch name"));
        // The new name, or the old name in the new course, must not clash with another batch of that course
        if ((request.getBatchName() != null || request.getCourseId() != null)
                && batchRepository.existsByCourseIdAndBatchNameIgnoreCaseAndIdNot(
                batch.getCourse().getId(), batch.getBatchName(), batch.getId())) {
            throw duplicateBatch(batch.getBatchName(), batch.getCourse());
        }
        if (request.getStartDate() != null) batch.setStartDate(request.getStartDate());
        if (request.getEndDate() != null) batch.setEndDate(request.getEndDate());

        if (batch.getStartDate() != null && batch.getEndDate() != null
                && batch.getEndDate().isBefore(batch.getStartDate())) {
            throw new IllegalArgumentException("End date cannot be before the start date");
        }

        if (request.getFee() != null) {
            if (request.getFee().compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Fee must be greater than zero");
            }
            batch.setFee(request.getFee());
        }
        if (Boolean.TRUE.equals(request.getClearMaxStudents())) {
            batch.setMaxStudents(null);
        } else if (request.getMaxStudents() != null) {
            if (request.getMaxStudents() < 1) {
                throw new IllegalArgumentException("Maximum students must be at least 1");
            }
            // Lowering the limit below the seats already taken is allowed: it only stops new registrations
            batch.setMaxStudents(request.getMaxStudents());
        }

        if (Boolean.TRUE.equals(request.getClearRegistrationDates())) {
            batch.setRegistrationStartDate(null);
            batch.setRegistrationEndDate(null);
        }
        if (request.getRegistrationStartDate() != null) batch.setRegistrationStartDate(request.getRegistrationStartDate());
        if (request.getRegistrationEndDate() != null) batch.setRegistrationEndDate(request.getRegistrationEndDate());
        checkRegistrationWindow(batch.getRegistrationStartDate(), batch.getRegistrationEndDate());

        if (Boolean.TRUE.equals(request.getClearClassTime())) {
            batch.setClassStartTime(null);
            batch.setClassEndTime(null);
        }
        if (request.getClassStartTime() != null) batch.setClassStartTime(withoutSeconds(request.getClassStartTime()));
        if (request.getClassEndTime() != null) batch.setClassEndTime(withoutSeconds(request.getClassEndTime()));
        checkClassTime(batch.getClassStartTime(), batch.getClassEndTime());
        if (request.getSupervisorName() != null) batch.setSupervisorName(cleanName(request.getSupervisorName()));

        if (request.getStatus() != null) {
            batch.setStatus(requireText(request.getStatus(), "Status").toUpperCase(Locale.ROOT));
        }
        if (request.getIsActive() != null) batch.setIsActive(request.getIsActive());

        return batchRepository.save(batch);
    }

    private static DuplicateResourceException duplicateBatch(String batchName, InternshipCourse course) {
        return new DuplicateResourceException("A batch named '" + batchName + "' already exists in the course '"
                + course.getName() + "'");
    }

    // Registration may close no earlier than it opens (either date may be empty)
    private static void checkRegistrationWindow(java.time.LocalDateTime start, java.time.LocalDateTime end) {
        if (start != null && end != null && end.isBefore(start)) {
            throw new IllegalArgumentException("Registration end date cannot be before the registration start date");
        }
    }

    // End must be after start (either may be empty)
    private static void checkClassTime(java.time.LocalTime start, java.time.LocalTime end) {
        if (start != null && end != null && !end.isAfter(start)) {
            throw new IllegalArgumentException("Class end time must be after the class start time");
        }
    }

    private static java.time.LocalTime withoutSeconds(java.time.LocalTime time) {
        return time == null ? null : time.withSecond(0).withNano(0);
    }

    // Trims and collapses spaces; empty becomes null
    private static String cleanName(String name) {
        if (name == null) {
            return null;
        }
        String clean = name.trim().replaceAll("\\s+", " ");
        return clean.isEmpty() ? null : clean;
    }

    @Transactional
    public void deleteBatch(Integer id) {
        InternshipBatch batch = findBatch(id);

        long registrations = registrationRepository.countByBatchId(id);
        if (registrations > 0) {
            throw inUse("batch", registrations + " registration(s)", true);
        }
        long groups = whatsappGroupRepository.countByBatchId(id);
        if (groups > 0) {
            throw inUse("batch", groups + " WhatsApp group(s)", true);
        }
        batchRepository.delete(batch);
    }

    // =====================================================================
    // HELPERS
    // =====================================================================
    private University findUniversity(Integer id) {
        return universityRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("University not found: " + id));
    }

    private District findDistrict(Integer id) {
        return districtRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("District not found: " + id));
    }

    private College findCollege(Integer id) {
        return collegeRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("College not found: " + id));
    }

    private InternshipCourse findCourse(Integer id) {
        return courseRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Course not found: " + id));
    }

    private InternshipBatch findBatch(Integer id) {
        return batchRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Batch not found: " + id));
    }

    private ResourceInUseException inUse(String what, String usedBy, boolean canDeactivate) {
        return new ResourceInUseException("Cannot delete this " + what + " because it is used by " + usedBy + "."
                + (canDeactivate ? " Set it to inactive instead." : " Remove or move those first."));
    }

    private String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " is required");
        }
        return value.trim();
    }

    private String normalizeCode(String code) {
        return (code == null || code.isBlank()) ? null : code.trim();
    }

    private int nonNegative(Integer value, String label) {
        if (value == null) {
            return 0;
        }
        if (value < 0) {
            throw new IllegalArgumentException(label + " cannot be negative");
        }
        return value;
    }
}