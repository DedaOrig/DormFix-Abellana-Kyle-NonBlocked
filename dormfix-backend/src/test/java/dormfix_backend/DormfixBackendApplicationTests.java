package dormfix_backend;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.springframework.boot.test.context.SpringBootTest;
import dormfix_backend.model.MaintenanceTransaction;
import dormfix_backend.model.MaintenanceRequest;
import dormfix_backend.model.MaintenanceStatus;
import dormfix_backend.model.UserAccount;
import dormfix_backend.dto.CreateMaintenanceRequestRequest;
import dormfix_backend.dto.UpdateStatusRequest;
import dormfix_backend.controller.MaintenanceRequestController;
import dormfix_backend.service.AdminBootstrapService;
import dormfix_backend.service.BrevoEmailService;
import dormfix_backend.service.CloudinaryService;
import dormfix_backend.service.InMemoryStore;
import dormfix_backend.service.SessionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;

@SpringBootTest
class DormfixBackendApplicationTests {
    @Autowired
    private InMemoryStore store;

    @Autowired
    private SessionService sessionService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private BrevoEmailService emailService;

    @Autowired
    private CloudinaryService cloudinaryService;

	@Test
	void contextLoads() {
	}

	@Test
	void passwordAndSessionLifecycleWork() {
	    UserAccount user = new UserAccount();
	    user.setId("tenant-test");
	    user.setName("Tenant Test");
	    user.setEmail("tenant@test.local");
	    user.setRole("TENANT");
	    user.setPasswordHash(passwordEncoder.encode("password123"));
	    store.saveUser(user);

	    String token = sessionService.createSession(user);
	    SessionService.Session session = sessionService.getSession("Bearer " + token);

	    assert session != null;
	    assert session.user().getId().equals("tenant-test");
	    sessionService.invalidate("Bearer " + token);
	    assert sessionService.getSession("Bearer " + token) == null;
	}

	@Test
	void maintenanceRequestStoreSupportsTenantFiltering() {
	    MaintenanceRequest request = new MaintenanceRequest();
	    request.setId("request-test");
	    request.setTenantId("tenant-test");
	    request.setStatus(MaintenanceStatus.PENDING);
	    request.setCreatedAt(Instant.now());
	    store.saveRequest(request);

	    assert store.findRequest("request-test") == request;
	    assert store.findRequestsByTenant("tenant-test").stream()
	            .anyMatch(item -> item.getId().equals("request-test"));
	}

	@Test
	void bootstrapCreatesAdministratorWithHashedPassword() throws Exception {
	    String email = "bootstrap-admin@test.local";
	    AdminBootstrapService bootstrap = new AdminBootstrapService(
	            store,
	            passwordEncoder,
	            "Bootstrap Admin",
	            email,
	            "a-unique-test-password"
	    );

	    bootstrap.run(new DefaultApplicationArguments(new String[0]));

	    UserAccount admin = store.findUserByEmail(email);
	    assert admin != null;
	    assert admin.getRole().equals("ADMIN");
	    assert passwordEncoder.matches("a-unique-test-password", admin.getPasswordHash());
	    assert !admin.getPasswordHash().equals("a-unique-test-password");
	}

	@Test
	void deletingAccountRemovesRequestsOwnedOrAssignedToIt() {
	    String userId = "delete-linked-account-test";
	    UserAccount user = new UserAccount();
	    user.setId(userId);
	    user.setName("Delete Test");
	    user.setEmail("delete-test@test.local");
	    user.setRole("TENANT");
	    user.setPasswordHash(passwordEncoder.encode("password123"));
	    store.saveUser(user);

	    MaintenanceRequest ownedRequest = new MaintenanceRequest();
	    ownedRequest.setId("delete-owned-request-test");
	    ownedRequest.setTenantId(userId);
	    ownedRequest.setStatus(MaintenanceStatus.PENDING);
	    ownedRequest.setCreatedAt(Instant.now());
	    store.saveRequest(ownedRequest);

	    MaintenanceRequest assignedRequest = new MaintenanceRequest();
	    assignedRequest.setId("delete-assigned-request-test");
	    assignedRequest.setTenantId("another-tenant");
	    assignedRequest.setAssignedTo(userId);
	    assignedRequest.setStatus(MaintenanceStatus.PENDING);
	    assignedRequest.setCreatedAt(Instant.now());
	    store.saveRequest(assignedRequest);

	    MaintenanceRequest unrelatedRequest = new MaintenanceRequest();
	    unrelatedRequest.setId("unrelated-request-test");
	    unrelatedRequest.setTenantId("another-tenant");
	    unrelatedRequest.setStatus(MaintenanceStatus.PENDING);
	    unrelatedRequest.setCreatedAt(Instant.now());
	    store.saveRequest(unrelatedRequest);

	    store.deleteUserAndLinkedRequests(userId);

	    assert store.findUserById(userId) == null;
	    assert store.findRequest(ownedRequest.getId()) == null;
	    assert store.findRequest(assignedRequest.getId()) == null;
	    assert store.findRequest(unrelatedRequest.getId()) != null;
	}

	@Test
	void adminAndAssignedStaffStatusChangesRecordTimestampsVisibleToTenant() {
	    UserAccount admin = testUser("status-admin-test", "ADMIN");
	    UserAccount staff = testUser("status-staff-test", "MAINTENANCE_STAFF");
	    UserAccount tenant = testUser("status-tenant-test", "TENANT");
	    store.saveUser(admin);
	    store.saveUser(staff);
	    store.saveUser(tenant);

	    MaintenanceRequestController controller = new MaintenanceRequestController(
	            store, cloudinaryService, emailService, sessionService
	    );
	    String adminToken = sessionService.createSession(admin);
	    String staffToken = sessionService.createSession(staff);
	    String tenantToken = sessionService.createSession(tenant);
	    MaintenanceRequest request = controller.create(
	            new CreateMaintenanceRequestRequest(
	                    "Plumbing", "Leaking sink", "Room 12", List.of()
	            ),
	            "Bearer " + tenantToken
	    ).getBody();
	    assert request != null;
	    request.setAssignedTo(staff.getId());
	    store.saveRequest(request);

	    controller.updateStatus(
	            request.getId(),
	            new UpdateStatusRequest(MaintenanceStatus.IN_PROGRESS, "Work started"),
	            "Bearer " + adminToken
	    );
	    assertThrows(IllegalArgumentException.class, () -> controller.updateStatus(
	            request.getId(),
	            new UpdateStatusRequest(MaintenanceStatus.PENDING, "Move backward as staff"),
	            "Bearer " + staffToken
	    ));
	    assertThrows(IllegalArgumentException.class, () -> controller.updateStatus(
	            request.getId(),
	            new UpdateStatusRequest(MaintenanceStatus.PENDING, "Move backward as admin"),
	            "Bearer " + adminToken
	    ));
	    controller.updateStatus(
	            request.getId(),
	            new UpdateStatusRequest(MaintenanceStatus.COMPLETED, "Work finished"),
	            "Bearer " + staffToken
	    );

	    MaintenanceRequest updated = controller.getById(request.getId(), "Bearer " + tenantToken);
	    assert updated.getStatusHistory().size() == 3;
	    assert updated.getStatusHistory().get(1).changedAt() != null;
	    assert updated.getStatusHistory().get(1).changedBy().equals(admin.getId());
	    assert updated.getStatusHistory().get(2).changedAt() != null;
	    assert updated.getStatusHistory().get(2).changedBy().equals(staff.getId());
	    assert !updated.getStatusHistory().get(2).changedAt()
	            .isBefore(updated.getStatusHistory().get(1).changedAt());

	    List<MaintenanceTransaction> tenantTransactions = store.findTransactionsByUser(tenant.getId());
	    assert tenantTransactions.size() == 3;
	    assert tenantTransactions.stream().anyMatch(transaction ->
	            transaction.action().equals("REQUEST_SUBMITTED")
	                    && transaction.actorId().equals(tenant.getId()));
	    assert tenantTransactions.stream().anyMatch(transaction ->
	            transaction.action().equals("STATUS_UPDATED")
	                    && transaction.actorId().equals(staff.getId()));
	    List<MaintenanceTransaction> staffTransactions = store.findTransactionsByUser(staff.getId());
	    assert staffTransactions.size() == 2;
	    assert staffTransactions.stream().allMatch(transaction ->
	            transaction.maintenanceStaffId().equals(staff.getId()));
	}

	@Test
	void tenantCanDeleteOnlyOwnCompletedRequests() {
	    UserAccount tenant = testUser("delete-request-tenant-test", "TENANT");
	    UserAccount otherTenant = testUser("delete-request-other-tenant-test", "TENANT");
	    store.saveUser(tenant);
	    store.saveUser(otherTenant);

	    MaintenanceRequest completedRequest = requestForTenant(
	            "tenant-completed-request-test", tenant.getId(), MaintenanceStatus.COMPLETED
	    );
	    MaintenanceRequest pendingRequest = requestForTenant(
	            "tenant-pending-request-test", tenant.getId(), MaintenanceStatus.PENDING
	    );
	    MaintenanceRequest otherTenantRequest = requestForTenant(
	            "other-tenant-completed-request-test", otherTenant.getId(), MaintenanceStatus.COMPLETED
	    );
	    store.saveRequest(completedRequest);
	    store.saveRequest(pendingRequest);
	    store.saveRequest(otherTenantRequest);

	    MaintenanceRequestController controller = new MaintenanceRequestController(
	            store, cloudinaryService, emailService, sessionService
	    );
	    String tenantToken = sessionService.createSession(tenant);

	    assert controller.deleteRequest(
	            completedRequest.getId(), "Bearer " + tenantToken
	    ).getStatusCode().value() == 204;
	    assert store.findRequest(completedRequest.getId()) == null;
	    assertThrows(IllegalArgumentException.class, () -> controller.deleteRequest(
	            pendingRequest.getId(), "Bearer " + tenantToken
	    ));
	    assertThrows(IllegalArgumentException.class, () -> controller.deleteRequest(
	            otherTenantRequest.getId(), "Bearer " + tenantToken
	    ));
	    assert store.findRequest(pendingRequest.getId()) != null;
	    assert store.findRequest(otherTenantRequest.getId()) != null;
	}

	private UserAccount testUser(String id, String role) {
	    UserAccount user = new UserAccount();
	    user.setId(id);
	    user.setName(id);
	    user.setEmail(id + "@test.local");
	    user.setRole(role);
	    user.setPasswordHash(passwordEncoder.encode("password123"));
	    return user;
	}

	private MaintenanceRequest requestForTenant(String id, String tenantId, MaintenanceStatus status) {
	    MaintenanceRequest request = new MaintenanceRequest();
	    request.setId(id);
	    request.setTenantId(tenantId);
	    request.setStatus(status);
	    request.setCreatedAt(Instant.now());
	    return request;
	}
}
