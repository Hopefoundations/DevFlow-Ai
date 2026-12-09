package com.devflow.apiclient.service;

import com.devflow.activity.ActivityService;
import com.devflow.apiclient.domain.ApiCollection;
import com.devflow.apiclient.domain.ApiFolder;
import com.devflow.apiclient.domain.ApiRequest;
import com.devflow.apiclient.dto.ApiDtos.CollectionDto;
import com.devflow.apiclient.repository.ApiFolderRepository;
import com.devflow.apiclient.repository.ApiRequestRepository;
import com.devflow.common.error.ApiException;
import com.devflow.common.web.KeyValue;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.service.WorkspaceAccessService;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Import/export of collections.
 * <ul>
 *   <li>Export: DevFlow JSON format ({@code "format": "devflow-collection", "version": 1}).</li>
 *   <li>Import: DevFlow format, or Postman Collection v2.0/v2.1 (folders, requests, headers, raw bodies).</li>
 * </ul>
 * Secrets are not part of collections (they live in encrypted environments), so exports are safe to share.
 */
@Service
public class CollectionTransferService {

    public static final String FORMAT = "devflow-collection";
    private static final int MAX_REQUESTS = 1000;
    private static final int MAX_DEPTH = 6;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ExportItem(String type, String name, List<ExportItem> items, String method, String url,
                             List<KeyValue> headers, List<KeyValue> queryParams, String body, String bodyType,
                             String description) {
    }

    public record ExportDocument(String format, int version, String name, String description, List<ExportItem> items) {
    }

    private final CollectionService collections;
    private final ApiFolderRepository folders;
    private final ApiRequestRepository requests;
    private final WorkspaceAccessService access;
    private final ActivityService activity;

    public CollectionTransferService(CollectionService collections, ApiFolderRepository folders,
                                     ApiRequestRepository requests, WorkspaceAccessService access,
                                     ActivityService activity) {
        this.collections = collections;
        this.folders = folders;
        this.requests = requests;
        this.access = access;
        this.activity = activity;
    }

    // ------------------------------------------------------------------ export

    @Transactional(readOnly = true)
    public ExportDocument export(UUID workspaceId, UUID collectionId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        ApiCollection c = collections.loadCollection(workspaceId, collectionId);
        List<ApiFolder> allFolders = folders.findByCollectionIdOrderByPositionAscNameAsc(collectionId);
        List<ApiRequest> allRequests = requests.findByCollectionIdOrderByPositionAscNameAsc(collectionId);
        return new ExportDocument(FORMAT, 1, c.getName(), c.getDescription(), exportLevel(null, allFolders, allRequests));
    }

    private List<ExportItem> exportLevel(UUID parentId, List<ApiFolder> allFolders, List<ApiRequest> allRequests) {
        List<ExportItem> items = new ArrayList<>();
        for (ApiFolder f : allFolders) {
            if (Objects.equals(f.getParentFolderId(), parentId)) {
                items.add(new ExportItem("folder", f.getName(), exportLevel(f.getId(), allFolders, allRequests),
                        null, null, null, null, null, null, null));
            }
        }
        for (ApiRequest r : allRequests) {
            if (Objects.equals(r.getFolderId(), parentId)) {
                items.add(new ExportItem("request", r.getName(), null, r.getMethod().name(), r.getUrl(), r.getHeaders(),
                        r.getQueryParams(), r.getBody(), r.getBodyType().name(), r.getDescription()));
            }
        }
        return items;
    }

    // ------------------------------------------------------------------ import

    @Transactional
    public CollectionDto importCollection(UUID workspaceId, UUID userId, JsonNode doc) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        if (doc == null || !doc.isObject()) {
            throw ApiException.badRequest("Import file must be a JSON object");
        }
        int[] counter = {0};
        ApiCollection c;
        if (FORMAT.equals(doc.path("format").asText())) {
            c = collections.newCollection(workspaceId, userId, text(doc, "name"), text(doc, "description"));
            importDevflowItems(c.getId(), null, doc.path("items"), 0, counter);
        } else if (doc.path("info").path("schema").asText().contains("getpostman.com/json/collection/v2")) {
            JsonNode info = doc.path("info");
            String description = info.path("description").isTextual() ? info.path("description").asText() : null;
            c = collections.newCollection(workspaceId, userId, text(info, "name"), truncate(description, 2000));
            importPostmanItems(c.getId(), null, doc.path("item"), 0, counter);
        } else {
            throw ApiException.badRequest("Unrecognized format. Supported: DevFlow collection export, Postman Collection v2.x");
        }
        activity.record(workspaceId, null, userId, "api_collection.imported", "API_COLLECTION", c.getId(),
                "Imported collection \"" + c.getName() + "\" (" + counter[0] + " requests)");
        return new CollectionDto(c.getId(), c.getName(), c.getDescription(), counter[0], c.getCreatedAt(), c.getUpdatedAt());
    }

    private void importDevflowItems(UUID collectionId, UUID parentId, JsonNode items, int depth, int[] counter) {
        if (!items.isArray()) {
            return;
        }
        checkDepth(depth);
        int pos = 0;
        for (JsonNode item : items) {
            String type = item.path("type").asText();
            if ("folder".equals(type)) {
                UUID folderId = saveFolder(collectionId, parentId, text(item, "name"), pos++);
                importDevflowItems(collectionId, folderId, item.path("items"), depth + 1, counter);
            } else if ("request".equals(type)) {
                saveRequest(collectionId, parentId, text(item, "name"), text(item, "method"), text(item, "url"),
                        keyValues(item.path("headers"), "enabled"), keyValues(item.path("queryParams"), "enabled"),
                        text(item, "body"), text(item, "bodyType"), text(item, "description"), pos++, counter);
            }
        }
    }

    private void importPostmanItems(UUID collectionId, UUID parentId, JsonNode items, int depth, int[] counter) {
        if (!items.isArray()) {
            return;
        }
        checkDepth(depth);
        int pos = 0;
        for (JsonNode item : items) {
            if (item.has("item")) {
                UUID folderId = saveFolder(collectionId, parentId, text(item, "name"), pos++);
                importPostmanItems(collectionId, folderId, item.path("item"), depth + 1, counter);
            } else if (item.has("request")) {
                JsonNode req = item.path("request");
                String method = req.isTextual() ? "GET" : req.path("method").asText("GET");
                JsonNode urlNode = req.isTextual() ? req : req.path("url");
                String url = urlNode.isTextual() ? urlNode.asText() : urlNode.path("raw").asText("");
                List<KeyValue> headers = new ArrayList<>();
                for (JsonNode h : req.path("header")) {
                    headers.add(new KeyValue(h.path("key").asText(), h.path("value").asText(""), !h.path("disabled").asBoolean(false)));
                }
                String body = null;
                String bodyType = "NONE";
                JsonNode b = req.path("body");
                if ("raw".equals(b.path("mode").asText())) {
                    body = b.path("raw").asText("");
                    String lang = b.path("options").path("raw").path("language").asText("");
                    boolean jsonHeader = headers.stream().anyMatch(h -> h.key().equalsIgnoreCase("content-type")
                            && h.value().toLowerCase(Locale.ROOT).contains("json"));
                    bodyType = "json".equalsIgnoreCase(lang) || jsonHeader ? "JSON" : "TEXT";
                }
                String description = req.path("description").isTextual() ? req.path("description").asText() : null;
                // Query params are part of Postman's raw URL, so they are not duplicated into queryParams.
                saveRequest(collectionId, parentId, text(item, "name"), method, url, headers, List.of(), body, bodyType,
                        description, pos++, counter);
            }
        }
    }

    private UUID saveFolder(UUID collectionId, UUID parentId, String name, int position) {
        ApiFolder f = new ApiFolder();
        f.setCollectionId(collectionId);
        f.setParentFolderId(parentId);
        f.setName(truncate(name == null || name.isBlank() ? "Folder" : name.trim(), 120));
        f.setPosition(position);
        return folders.save(f).getId();
    }

    private void saveRequest(UUID collectionId, UUID folderId, String name, String method, String url,
                             List<KeyValue> headers, List<KeyValue> params, String body, String bodyType,
                             String description, int position, int[] counter) {
        if (++counter[0] > MAX_REQUESTS) {
            throw ApiException.badRequest("Import is limited to " + MAX_REQUESTS + " requests");
        }
        ApiRequest r = new ApiRequest();
        r.setCollectionId(collectionId);
        r.setFolderId(folderId);
        r.setName(truncate(name == null || name.isBlank() ? "Request" : name.trim(), 160));
        r.setMethod(parseMethod(method));
        r.setUrl(truncate(url == null ? "" : url.trim(), 4000));
        r.setHeaders(new ArrayList<>(CollectionService.clean(headers).stream().limit(100).toList()));
        r.setQueryParams(new ArrayList<>(CollectionService.clean(params).stream().limit(100).toList()));
        r.setBody(body);
        r.setBodyType(parseBodyType(bodyType));
        r.setDescription(truncate(description, 2000));
        r.setPosition(position);
        requests.save(r);
    }

    private static ApiRequest.Method parseMethod(String m) {
        try {
            return ApiRequest.Method.valueOf(m == null ? "GET" : m.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Unsupported HTTP method in import: " + m + " (supported: GET, POST, PUT, PATCH, DELETE)");
        }
    }

    private static ApiRequest.BodyType parseBodyType(String t) {
        try {
            return t == null ? ApiRequest.BodyType.NONE : ApiRequest.BodyType.valueOf(t.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return ApiRequest.BodyType.TEXT;
        }
    }

    private static List<KeyValue> keyValues(JsonNode arr, String enabledField) {
        List<KeyValue> out = new ArrayList<>();
        if (arr.isArray()) {
            for (JsonNode n : arr) {
                out.add(new KeyValue(n.path("key").asText(), n.path("value").asText(""), n.path(enabledField).asBoolean(true)));
            }
        }
        return out;
    }

    private static void checkDepth(int depth) {
        if (depth > MAX_DEPTH) {
            throw ApiException.badRequest("Folders are nested too deeply (maximum " + MAX_DEPTH + " levels)");
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isTextual() ? v.asText() : null;
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
