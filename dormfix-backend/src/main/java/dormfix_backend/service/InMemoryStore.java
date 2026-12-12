package dormfix_backend.service;

import dormfix_backend.model.MaintenanceRequest;
import dormfix_backend.model.MaintenanceStatus;
import dormfix_backend.model.MaintenanceTransaction;
import dormfix_backend.model.StatusHistory;
import dormfix_backend.model.UserAccount;
import com.google.cloud.Timestamp;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.WriteBatch;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

@Service
public class InMemoryStore {
    private final Map<String, MaintenanceRequest> requests = new ConcurrentHashMap<>();
    private final Map<String, MaintenanceTransaction> transactions = new ConcurrentHashMap<>();
    private final Map<String, UserAccount> users = new ConcurrentHashMap<>();
    private Firestore firestore;

    @Autowired(required = false)
    public void setFirestore(Firestore firestore) {
        this.firestore = firestore;
    }

    public void saveRequest(MaintenanceRequest request) {
        requests.put(request.getId(), request);
        if (firestore == null) return;
        try {
            firestore.collection("maintenanceRequests").document(request.getId())
                    .set(toRequestMap(request)).get();
        } catch (InterruptedException | ExecutionException ex) {
            throw new IllegalStateException("Could not save maintenance request", ex);
        }
    }

    public void saveRequestAndTransaction(
            MaintenanceRequest request,
            MaintenanceTransaction transaction
    ) {
        if (firestore == null) {
            requests.put(request.getId(), request);
            transactions.put(transaction.id(), transaction);
            return;
        }
        try {
            WriteBatch batch = firestore.batch();
            batch.set(
                    firestore.collection("maintenanceRequests").document(request.getId()),
                    toRequestMap(request)
            );
            batch.set(
                    firestore.collection("transactions").document(transaction.id()),
                    toTransactionMap(transaction)
            );
            batch.commit().get();
            requests.put(request.getId(), request);
            transactions.put(transaction.id(), transaction);
        } catch (InterruptedException ex) {
            requests.remove(request.getId());
            transactions.remove(transaction.id());
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Could not save maintenance request transaction", ex);
        } catch (ExecutionException ex) {
            requests.remove(request.getId());
            transactions.remove(transaction.id());
            throw new IllegalStateException("Could not save maintenance request transaction", ex);
        }
    }

    public MaintenanceRequest findRequest(String id) {
        MaintenanceRequest cached = requests.get(id);
        if (cached != null) return cached;
        if (firestore == null) return null;
        try {
            DocumentSnapshot document = firestore.collection("maintenanceRequests")
                    .document(id).get().get();
            if (!document.exists()) return null;
            MaintenanceRequest request = fromRequestDocument(document);
            requests.put(id, request);
            return request;
        } catch (InterruptedException | ExecutionException ex) {
            throw new IllegalStateException("Could not retrieve maintenance request", ex);
        }
    }

    public void deleteRequest(String id) {
        if (firestore == null) {
            requests.remove(id);
            return;
        }
        try {
            firestore.collection("maintenanceRequests").document(id).delete().get();
            requests.remove(id);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Could not delete maintenance request", ex);
        } catch (ExecutionException ex) {
            throw new IllegalStateException("Could not delete maintenance request", ex);
        }
    }

    public List<MaintenanceRequest> findAllRequests() {
        if (firestore == null) {
            return requests.values().stream()
                    .sorted(Comparator.comparing(
                            MaintenanceRequest::getCreatedAt,
                            Comparator.nullsLast(Comparator.reverseOrder())
                    ))
                    .collect(Collectors.toList());
        }
        try {
            List<MaintenanceRequest> result = firestore.collection("maintenanceRequests")
                    .get().get().getDocuments().stream()
                    .map(this::fromRequestDocument)
                    .collect(Collectors.toList());
            result.forEach(request -> requests.put(request.getId(), request));
            return result.stream()
                    .sorted(Comparator.comparing(
                            MaintenanceRequest::getCreatedAt,
                            Comparator.nullsLast(Comparator.reverseOrder())
                    ))
                    .collect(Collectors.toList());
        } catch (InterruptedException | ExecutionException ex) {
            throw new IllegalStateException("Could not retrieve maintenance requests", ex);
        }
    }

    public List<MaintenanceRequest> findRequestsByTenant(String tenantId) {
        List<MaintenanceRequest> result = new ArrayList<>();
        for (MaintenanceRequest request : findAllRequests()) {
            if (tenantId.equals(request.getTenantId())) result.add(request);
        }
        return result;
    }

    public List<MaintenanceRequest> findRequestsAssignedTo(String staffId) {
        List<MaintenanceRequest> result = new ArrayList<>();
        for (MaintenanceRequest request : findAllRequests()) {
            if (staffId.equals(request.getAssignedTo())) result.add(request);
        }
        return result;
    }

    public List<MaintenanceTransaction> findTransactionsByUser(String userId) {
        if (firestore == null) {
            return transactions.values().stream()
                    .filter(transaction -> userId.equals(transaction.tenantId())
                            || userId.equals(transaction.maintenanceStaffId())
                            || userId.equals(transaction.actorId()))
                    .sorted(Comparator.comparing(
                            MaintenanceTransaction::occurredAt,
                            Comparator.nullsLast(Comparator.reverseOrder())
                    ))
                    .toList();
        }
        try {
            Map<String, MaintenanceTransaction> result = new java.util.HashMap<>();
            for (String field : List.of("tenantId", "maintenanceStaffId", "actorId")) {
                firestore.collection("transactions")
                        .whereEqualTo(field, userId)
                        .get().get().getDocuments()
                        .forEach(document -> {
                            MaintenanceTransaction transaction = fromTransactionDocument(document);
                            result.put(transaction.id(), transaction);
                        });
            }
            return result.values().stream()
                    .sorted(Comparator.comparing(
                            MaintenanceTransaction::occurredAt,
                            Comparator.nullsLast(Comparator.reverseOrder())
                    ))
                    .toList();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Could not retrieve user transactions", ex);
        } catch (ExecutionException ex) {
            throw new IllegalStateException("Could not retrieve user transactions", ex);
        }
    }

    public void saveUser(UserAccount user) {
        users.put(user.getId(), user);
        if (firestore == null) return;
        try {
            firestore.collection("users").document(user.getId()).set(toUserMap(user)).get();
        } catch (InterruptedException | ExecutionException ex) {
            throw new IllegalStateException("Could not save user", ex);
        }
    }

    public UserAccount findUserByEmail(String email) {
        for (UserAccount cached : users.values()) {
            if (email.equalsIgnoreCase(cached.getEmail())) return cached;
        }
        if (firestore == null) return null;
        try {
            var documents = firestore.collection("users")
                    .whereEqualTo("email", email.toLowerCase())
                    .limit(1).get().get().getDocuments();
            if (!documents.isEmpty()) {
                UserAccount user = fromUserDocument(documents.get(0));
                users.put(user.getId(), user);
                return user;
            }
        } catch (InterruptedException | ExecutionException ex) {
            throw new IllegalStateException("Could not retrieve user", ex);
        }
        return null;
    }

    public UserAccount findUserById(String id) {
        UserAccount cached = users.get(id);
        if (cached != null) return cached;
        if (firestore == null) return null;
        try {
            DocumentSnapshot document = firestore.collection("users").document(id).get().get();
            if (!document.exists()) return null;
            UserAccount user = fromUserDocument(document);
            users.put(id, user);
            return user;
        } catch (InterruptedException | ExecutionException ex) {
            throw new IllegalStateException("Could not retrieve user", ex);
        }
    }

    public List<UserAccount> findUsersByRole(String role) {
        if (firestore == null) {
            return users.values().stream()
                    .filter(user -> role.equalsIgnoreCase(user.getRole()))
                    .collect(Collectors.toList());
        }
        try {
            List<UserAccount> result = firestore.collection("users")
                    .whereEqualTo("role", role.toUpperCase())
                    .get().get().getDocuments().stream()
                    .map(this::fromUserDocument)
                    .collect(Collectors.toList());
            result.forEach(user -> users.put(user.getId(), user));
            return result;
        } catch (InterruptedException | ExecutionException ex) {
            throw new IllegalStateException("Could not retrieve users", ex);
        }
    }

    public List<UserAccount> findAllUsers() {
        if (firestore == null) {
            return new ArrayList<>(users.values());
        }
        try {
            List<UserAccount> result = firestore.collection("users").get().get()
                    .getDocuments().stream()
                    .map(this::fromUserDocument)
                    .collect(Collectors.toList());
            result.forEach(user -> users.put(user.getId(), user));
            return result;
        } catch (InterruptedException | ExecutionException ex) {
            throw new IllegalStateException("Could not retrieve users", ex);
        }
    }

    public void deleteUserAndLinkedRequests(String userId) {
        if (firestore == null) {
            users.remove(userId);
            requests.entrySet().removeIf(entry -> userId.equals(entry.getValue().getTenantId())
                    || userId.equals(entry.getValue().getAssignedTo()));
            return;
        }

        try {
            Map<String, DocumentReference> linkedRequests = new java.util.HashMap<>();
            addLinkedRequestReferences(linkedRequests, "tenantId", userId);
            addLinkedRequestReferences(linkedRequests, "assignedTo", userId);

            DocumentReference userReference = firestore.collection("users").document(userId);
            List<DocumentReference> requestReferences = new ArrayList<>(linkedRequests.values());
            if (requestReferences.size() < 500) {
                WriteBatch batch = firestore.batch();
                requestReferences.forEach(batch::delete);
                batch.delete(userReference);
                batch.commit().get();
            } else {
                for (int start = 0; start < requestReferences.size(); start += 400) {
                    WriteBatch batch = firestore.batch();
                    int end = Math.min(start + 400, requestReferences.size());
                    requestReferences.subList(start, end).forEach(batch::delete);
                    batch.commit().get();
                }
                userReference.delete().get();
            }
            users.remove(userId);
            requestReferences.forEach(reference -> requests.remove(reference.getId()));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Could not delete account and linked requests", ex);
        } catch (ExecutionException ex) {
            throw new IllegalStateException("Could not delete account and linked requests", ex);
        }
    }

    private void addLinkedRequestReferences(
            Map<String, DocumentReference> references,
            String field,
            String userId
    ) throws InterruptedException, ExecutionException {
        firestore.collection("maintenanceRequests")
                .whereEqualTo(field, userId)
                .get()
                .get()
                .getDocuments()
                .forEach(document -> references.put(document.getId(), document.getReference()));
    }

    private Map<String, Object> toRequestMap(MaintenanceRequest request) {
        List<Map<String, Object>> history = request.getStatusHistory().stream()
                .map(item -> Map.<String, Object>of(
                        "status", item.status().name(),
                        "changedAt", Timestamp.ofTimeSecondsAndNanos(
                                item.changedAt().getEpochSecond(),
                                item.changedAt().getNano()
                        ),
                        "changedBy", item.changedBy() == null ? "" : item.changedBy(),
                        "note", item.note() == null ? "" : item.note()
                ))
                .collect(Collectors.toList());

        java.util.HashMap<String, Object> map = new java.util.HashMap<>();
        map.put("id", request.getId());
        map.put("tenantId", request.getTenantId() == null ? "" : request.getTenantId());
        map.put("tenantEmail", request.getTenantEmail() == null ? "" : request.getTenantEmail());
        map.put("category", request.getCategory() == null ? "" : request.getCategory());
        map.put("description", request.getDescription() == null ? "" : request.getDescription());
        map.put("location", request.getLocation() == null ? "" : request.getLocation());
        map.put("photoUrls", request.getPhotoUrls());
        map.put("status", request.getStatus().name());
        map.put("assignedTo", request.getAssignedTo() == null ? "" : request.getAssignedTo());
        map.put("assignedToEmail", request.getAssignedToEmail() == null ? "" : request.getAssignedToEmail());
        map.put("createdAt", request.getCreatedAt() == null
                ? Timestamp.now()
                : Timestamp.ofTimeSecondsAndNanos(
                        request.getCreatedAt().getEpochSecond(),
                        request.getCreatedAt().getNano()
                ));
        map.put("statusHistory", history);
        map.put("updatedAt", request.getUpdatedAt() == null
                ? Timestamp.now()
                : Timestamp.ofTimeSecondsAndNanos(
                        request.getUpdatedAt().getEpochSecond(),
                        request.getUpdatedAt().getNano()
                ));
        return map;
    }

    private Map<String, Object> toTransactionMap(MaintenanceTransaction transaction) {
        java.util.HashMap<String, Object> map = new java.util.HashMap<>();
        map.put("id", transaction.id());
        map.put("requestId", transaction.requestId());
        map.put("tenantId", transaction.tenantId() == null ? "" : transaction.tenantId());
        map.put("maintenanceStaffId", transaction.maintenanceStaffId() == null
                ? "" : transaction.maintenanceStaffId());
        map.put("actorId", transaction.actorId() == null ? "" : transaction.actorId());
        map.put("actorRole", transaction.actorRole() == null ? "" : transaction.actorRole());
        map.put("action", transaction.action());
        map.put("status", transaction.status().name());
        map.put("occurredAt", Timestamp.ofTimeSecondsAndNanos(
                transaction.occurredAt().getEpochSecond(),
                transaction.occurredAt().getNano()
        ));
        map.put("note", transaction.note() == null ? "" : transaction.note());
        map.put("category", transaction.category() == null ? "" : transaction.category());
        map.put("location", transaction.location() == null ? "" : transaction.location());
        return map;
    }

    private MaintenanceTransaction fromTransactionDocument(DocumentSnapshot document) {
        Timestamp occurredAt = document.getTimestamp("occurredAt");
        String status = document.getString("status");
        return new MaintenanceTransaction(
                document.getId(),
                document.getString("requestId"),
                document.getString("tenantId"),
                document.getString("maintenanceStaffId"),
                document.getString("actorId"),
                document.getString("actorRole"),
                document.getString("action"),
                status == null ? MaintenanceStatus.PENDING : MaintenanceStatus.valueOf(status),
                occurredAt == null ? null
                        : Instant.ofEpochSecond(occurredAt.getSeconds(), occurredAt.getNanos()),
                document.getString("note"),
                document.getString("category"),
                document.getString("location")
        );
    }

    @SuppressWarnings("unchecked")
    private MaintenanceRequest fromRequestDocument(DocumentSnapshot document) {
        MaintenanceRequest request = new MaintenanceRequest();
        request.setId(document.getId());
        request.setTenantId(document.getString("tenantId"));
        request.setTenantEmail(document.getString("tenantEmail"));
        request.setCategory(document.getString("category"));
        request.setDescription(document.getString("description"));
        request.setLocation(document.getString("location"));
        Object photoUrlsValue = document.get("photoUrls");
        List<String> photoUrls = new ArrayList<>();
        if (photoUrlsValue instanceof List<?> values) {
            for (Object value : values) {
                if (value != null) photoUrls.add(value.toString());
            }
        }
        request.setPhotoUrls(photoUrls);
        request.setStatus(document.getString("status") == null
                ? MaintenanceStatus.PENDING
                : MaintenanceStatus.valueOf(document.getString("status")));
        request.setAssignedTo(document.getString("assignedTo"));
        request.setAssignedToEmail(document.getString("assignedToEmail"));

        Timestamp createdAt = document.getTimestamp("createdAt");
        request.setCreatedAt(createdAt == null ? null
                : Instant.ofEpochSecond(createdAt.getSeconds(), createdAt.getNanos()));
        Timestamp updatedAt = document.getTimestamp("updatedAt");
        request.setUpdatedAt(updatedAt == null ? null
                : Instant.ofEpochSecond(updatedAt.getSeconds(), updatedAt.getNanos()));

        List<StatusHistory> history = new ArrayList<>();
        Object historyValue = document.get("statusHistory");
        List<Map<String, Object>> records = new ArrayList<>();
        if (historyValue instanceof List<?> values) {
            for (Object value : values) {
                if (value instanceof Map<?, ?> rawRecord) {
                    Map<String, Object> record = new java.util.HashMap<>();
                    for (Map.Entry<?, ?> entry : rawRecord.entrySet()) {
                        record.put(String.valueOf(entry.getKey()), entry.getValue());
                    }
                    records.add(record);
                }
            }
        }
        if (records != null) {
            for (Map<String, Object> record : records) {
                Object statusValue = record.get("status");
                Timestamp changedTimestamp = record.get("changedAt") instanceof Timestamp timestamp
                        ? timestamp : null;
                history.add(new StatusHistory(
                        statusValue == null ? MaintenanceStatus.PENDING
                                : MaintenanceStatus.valueOf(statusValue.toString()),
                        changedTimestamp == null ? Instant.now()
                                : Instant.ofEpochSecond(
                                        changedTimestamp.getSeconds(),
                                        changedTimestamp.getNanos()
                                ),
                        String.valueOf(record.getOrDefault("changedBy", "")),
                        String.valueOf(record.getOrDefault("note", ""))
                ));
            }
        }
        request.setStatusHistory(history);
        return request;
    }

    private Map<String, Object> toUserMap(UserAccount user) {
        return Map.of(
                "id", user.getId(),
                "name", user.getName() == null ? "" : user.getName(),
                "email", user.getEmail() == null ? "" : user.getEmail(),
                "passwordHash", user.getPasswordHash() == null ? "" : user.getPasswordHash(),
                "role", user.getRole() == null ? "TENANT" : user.getRole(),
                "createdAt", user.getCreatedAt() == null
                        ? Timestamp.now()
                        : Timestamp.ofTimeSecondsAndNanos(
                                user.getCreatedAt().getEpochSecond(),
                                user.getCreatedAt().getNano()
                        )
        );
    }

    private UserAccount fromUserDocument(DocumentSnapshot document) {
        UserAccount user = new UserAccount();
        user.setId(document.getId());
        user.setName(document.getString("name"));
        user.setEmail(document.getString("email"));
        user.setPasswordHash(document.getString("passwordHash"));
        user.setRole(document.getString("role"));
        Timestamp createdAt = document.getTimestamp("createdAt");
        user.setCreatedAt(createdAt == null ? null
                : Instant.ofEpochSecond(createdAt.getSeconds(), createdAt.getNanos()));
        return user;
    }
}
