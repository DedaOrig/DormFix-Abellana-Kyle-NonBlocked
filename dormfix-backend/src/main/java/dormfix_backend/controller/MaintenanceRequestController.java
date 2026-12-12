package dormfix_backend.controller;

import dormfix_backend.dto.AssignRequest;
import dormfix_backend.dto.AccountSummary;
import dormfix_backend.dto.CreateMaintenanceRequestRequest;
import dormfix_backend.dto.DashboardSummary;
import dormfix_backend.dto.UpdateMaintenanceRequestRequest;
import dormfix_backend.dto.UpdateStatusRequest;
import dormfix_backend.model.MaintenanceRequest;
import dormfix_backend.model.MaintenanceStatus;
import dormfix_backend.model.MaintenanceTransaction;
import dormfix_backend.model.StatusHistory;
import dormfix_backend.model.UserAccount;
import dormfix_backend.service.BrevoEmailService;
import dormfix_backend.service.CloudinaryService;
import dormfix_backend.service.InMemoryStore;
import dormfix_backend.service.SessionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class MaintenanceRequestController {
    private final InMemoryStore store;
    private final CloudinaryService cloudinaryService;
    private final BrevoEmailService emailService;
    private final SessionService sessionService;

    public MaintenanceRequestController(
            InMemoryStore store,
            CloudinaryService cloudinaryService,
            BrevoEmailService emailService,
            SessionService sessionService
    ) {
        this.store = store;
        this.cloudinaryService = cloudinaryService;
        this.emailService = emailService;
        this.sessionService = sessionService;
    }

    @PostMapping(value = "/requests/photos", consumes = "multipart/form-data")
    public Map<String, List<String>> uploadPhotos(
            @RequestParam("files") List<MultipartFile> files,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        requireRole(authorization, "TENANT", "ADMIN");
        if (files == null || files.isEmpty()) {
            throw new IllegalArgumentException("At least one image is required");
        }
        if (files.size() > 5) {
            throw new IllegalArgumentException("A maximum of five images may be uploaded");
        }

        List<String> urls = new ArrayList<>();
        for (MultipartFile file : files) {
            urls.add(cloudinaryService.upload(file));
        }
        return Map.of("urls", urls);
    }

    @PostMapping("/requests")
    public ResponseEntity<MaintenanceRequest> create(
            @Valid @RequestBody CreateMaintenanceRequestRequest request,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        SessionService.Session session = requireRole(authorization, "TENANT");
        String tenantId = session.user().getId();
        String tenantEmail = session.user().getEmail();
        Instant now = Instant.now();
        MaintenanceRequest maintenanceRequest = new MaintenanceRequest();
        maintenanceRequest.setId(UUID.randomUUID().toString());
        maintenanceRequest.setTenantId(tenantId);
        maintenanceRequest.setTenantEmail(tenantEmail);
        maintenanceRequest.setCategory(request.category().trim());
        maintenanceRequest.setDescription(request.description().trim());
        maintenanceRequest.setLocation(request.location().trim());
        maintenanceRequest.setPhotoUrls(request.photoUrls() == null ? List.of() : request.photoUrls());
        maintenanceRequest.setStatus(MaintenanceStatus.PENDING);
        maintenanceRequest.setCreatedAt(now);
        maintenanceRequest.setUpdatedAt(now);
        maintenanceRequest.setStatusHistory(new ArrayList<>(
                List.of(new StatusHistory(MaintenanceStatus.PENDING, now, tenantId, "Request submitted"))
        ));
        store.saveRequestAndTransaction(
                maintenanceRequest,
                createTransaction(
                        maintenanceRequest, tenantId, session.user().getRole(),
                        "REQUEST_SUBMITTED", now, "Request submitted"
                )
        );
        if (maintenanceRequest.getTenantEmail() != null) {
            emailService.sendRequestConfirmation(
                    maintenanceRequest.getTenantEmail(),
                    maintenanceRequest.getId()
            );
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(maintenanceRequest);
    }

    @GetMapping("/requests")
    public List<MaintenanceRequest> getAll(
            @RequestParam(required = false) MaintenanceStatus status,
            @RequestParam(required = false) String category,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        requireRole(authorization, "ADMIN");
        return store.findAllRequests().stream()
                .filter(request -> status == null || request.getStatus() == status)
                .filter(request -> category == null || category.equalsIgnoreCase(request.getCategory()))
                .toList();
    }

    @GetMapping("/requests/{id}")
    public MaintenanceRequest getById(
            @PathVariable String id,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        SessionService.Session session = requireSession(authorization);
        MaintenanceRequest request = store.findRequest(id);
        if (request == null) throw new IllegalArgumentException("Maintenance request not found");
        if ("TENANT".equals(session.user().getRole())
                && !session.user().getId().equals(request.getTenantId())) {
            throw new IllegalArgumentException("You may only view your own requests");
        }
        if ("MAINTENANCE_STAFF".equals(session.user().getRole())
                && !session.user().getId().equals(request.getAssignedTo())) {
            throw new IllegalArgumentException("You may only view assigned requests");
        }
        return request;
    }

    @PutMapping("/requests/{id}")
    public MaintenanceRequest updateDetails(
            @PathVariable String id,
            @Valid @RequestBody UpdateMaintenanceRequestRequest request,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        requireRole(authorization, "ADMIN");
        MaintenanceRequest maintenanceRequest = findRequest(id);
        maintenanceRequest.setCategory(request.category().trim());
        maintenanceRequest.setDescription(request.description().trim());
        maintenanceRequest.setLocation(request.location().trim());
        maintenanceRequest.setUpdatedAt(Instant.now());
        store.saveRequest(maintenanceRequest);
        return maintenanceRequest;
    }

    @DeleteMapping("/requests/{id}")
    public ResponseEntity<Void> deleteRequest(
            @PathVariable String id,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        SessionService.Session session = requireRole(authorization, "TENANT");
        MaintenanceRequest maintenanceRequest = findRequest(id);
        if (!session.user().getId().equals(maintenanceRequest.getTenantId())) {
            throw new IllegalArgumentException("You may only delete your own requests");
        }
        if (maintenanceRequest.getStatus() != MaintenanceStatus.COMPLETED) {
            throw new IllegalArgumentException("Only completed requests can be deleted");
        }
        store.deleteRequest(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/tenants/{tenantId}/requests")
    public List<MaintenanceRequest> getTenantRequests(
            @PathVariable String tenantId,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        SessionService.Session session = requireSession(authorization);
        if ("TENANT".equals(session.user().getRole())
                && !session.user().getId().equals(tenantId)) {
            throw new IllegalArgumentException("You may only view your own requests");
        }
        if ("MAINTENANCE_STAFF".equals(session.user().getRole())) {
            throw new IllegalArgumentException("Maintenance staff cannot use the tenant request listing");
        }
        return store.findRequestsByTenant(tenantId);
    }

    @GetMapping("/staff/{staffId}/requests")
    public List<MaintenanceRequest> getStaffRequests(
            @PathVariable String staffId,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        SessionService.Session session = requireRole(authorization, "ADMIN", "MAINTENANCE_STAFF");
        if ("MAINTENANCE_STAFF".equals(session.user().getRole())
                && !session.user().getId().equals(staffId)) {
            throw new IllegalArgumentException("You may only view your assigned requests");
        }
        return store.findRequestsAssignedTo(staffId);
    }

    @PatchMapping("/requests/{id}/assign")
    public MaintenanceRequest assign(
            @PathVariable String id,
            @Valid @RequestBody AssignRequest request,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        SessionService.Session session = requireRole(authorization, "ADMIN");
        MaintenanceRequest maintenanceRequest = findRequest(id);
        UserAccount staff = store.findUserById(request.staffId());
        if (staff == null || !"MAINTENANCE_STAFF".equalsIgnoreCase(staff.getRole())) {
            throw new IllegalArgumentException("A valid maintenance staff account is required");
        }
        maintenanceRequest.setAssignedTo(staff.getId());
        maintenanceRequest.setAssignedToEmail(staff.getEmail());
        Instant now = Instant.now();
        maintenanceRequest.setUpdatedAt(now);
        store.saveRequestAndTransaction(
                maintenanceRequest,
                createTransaction(
                        maintenanceRequest, session.user().getId(), session.user().getRole(),
                        "REQUEST_ASSIGNED", now, "Assigned to maintenance staff"
                )
        );
        emailService.sendAssignmentNotification(
                staff.getEmail(),
                maintenanceRequest.getId()
        );
        return maintenanceRequest;
    }

    @PatchMapping("/requests/{id}/status")
    public MaintenanceRequest updateStatus(
            @PathVariable String id,
            @Valid @RequestBody UpdateStatusRequest request,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        SessionService.Session session = requireRole(authorization, "ADMIN", "MAINTENANCE_STAFF");
        MaintenanceRequest maintenanceRequest = findRequest(id);
        if ("MAINTENANCE_STAFF".equals(session.user().getRole())
                && !session.user().getId().equals(maintenanceRequest.getAssignedTo())) {
            throw new IllegalArgumentException("You may only update assigned requests");
        }
        if (maintenanceRequest.getStatus() == request.status()) {
            throw new IllegalArgumentException(
                    "Request is already " + request.status().name().replace('_', ' ')
            );
        }
        if (!isAllowedStatusTransition(maintenanceRequest.getStatus(), request.status())) {
            throw new IllegalArgumentException(
                    "Status can only move forward: Pending -> In Progress -> Completed"
            );
        }
        Instant now = Instant.now();
        maintenanceRequest.setStatus(request.status());
        maintenanceRequest.setUpdatedAt(now);
        maintenanceRequest.getStatusHistory().add(
                new StatusHistory(request.status(), now, session.user().getId(), request.note())
        );
        store.saveRequestAndTransaction(
                maintenanceRequest,
                createTransaction(
                        maintenanceRequest, session.user().getId(), session.user().getRole(),
                        "STATUS_UPDATED", now, request.note()
                )
        );
        if (maintenanceRequest.getTenantEmail() != null) {
            emailService.sendStatusUpdate(
                    maintenanceRequest.getTenantEmail(),
                    maintenanceRequest.getId(),
                    request.status().name().replace('_', ' ')
            );
        }
        return maintenanceRequest;
    }

    private boolean isAllowedStatusTransition(MaintenanceStatus current, MaintenanceStatus target) {
        return (current == MaintenanceStatus.PENDING && target == MaintenanceStatus.IN_PROGRESS)
                || (current == MaintenanceStatus.IN_PROGRESS && target == MaintenanceStatus.COMPLETED);
    }

    private MaintenanceTransaction createTransaction(
            MaintenanceRequest request,
            String actorId,
            String actorRole,
            String action,
            Instant occurredAt,
            String note
    ) {
        return new MaintenanceTransaction(
                UUID.randomUUID().toString(),
                request.getId(),
                request.getTenantId(),
                request.getAssignedTo(),
                actorId,
                actorRole,
                action,
                request.getStatus(),
                occurredAt,
                note,
                request.getCategory(),
                request.getLocation()
        );
    }

    @GetMapping("/dashboard")
    public DashboardSummary dashboard(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        requireRole(authorization, "ADMIN");
        List<MaintenanceRequest> requests = store.findAllRequests();
        long pending = requests.stream().filter(r -> r.getStatus() == MaintenanceStatus.PENDING).count();
        long inProgress = requests.stream().filter(r -> r.getStatus() == MaintenanceStatus.IN_PROGRESS).count();
        long completed = requests.stream().filter(r -> r.getStatus() == MaintenanceStatus.COMPLETED).count();
        return new DashboardSummary(requests.size(), pending, inProgress, completed);
    }

    @GetMapping("/staff")
    public List<AccountSummary> maintenanceStaff(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        requireRole(authorization, "ADMIN");
        return store.findUsersByRole("MAINTENANCE_STAFF").stream()
                .map(this::toAccountSummary)
                .toList();
    }

    @GetMapping("/accounts")
    public List<AccountSummary> accounts(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        requireRole(authorization, "ADMIN");
        return store.findAllUsers().stream()
                .map(this::toAccountSummary)
                .toList();
    }

    @DeleteMapping("/accounts/{userId}")
    public ResponseEntity<Void> deleteAccount(
            @PathVariable String userId,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        SessionService.Session session = requireRole(authorization, "ADMIN");
        if (session.user().getId().equals(userId)) {
            throw new IllegalArgumentException("You cannot delete your own administrator account");
        }

        UserAccount target = store.findUserById(userId);
        if (target == null) {
            throw new IllegalArgumentException("Account not found");
        }
        if ("ADMIN".equals(target.getRole()) && store.findUsersByRole("ADMIN").size() <= 1) {
            throw new IllegalArgumentException("The last administrator account cannot be deleted");
        }

        store.deleteUserAndLinkedRequests(userId);
        return ResponseEntity.noContent().build();
    }

    private AccountSummary toAccountSummary(UserAccount user) {
        return new AccountSummary(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                user.getCreatedAt()
        );
    }

    private MaintenanceRequest findRequest(String id) {
        MaintenanceRequest request = store.findRequest(id);
        if (request == null) throw new IllegalArgumentException("Maintenance request not found");
        return request;
    }

    private SessionService.Session requireSession(String authorization) {
        SessionService.Session session = sessionService.getSession(authorization);
        if (session == null) throw new IllegalArgumentException("Invalid or expired session");
        return session;
    }

    private SessionService.Session requireRole(String authorization, String... allowedRoles) {
        SessionService.Session session = requireSession(authorization);
        for (String role : allowedRoles) {
            if (role.equals(session.user().getRole())) return session;
        }
        throw new IllegalArgumentException("You do not have permission for this action");
    }
}
