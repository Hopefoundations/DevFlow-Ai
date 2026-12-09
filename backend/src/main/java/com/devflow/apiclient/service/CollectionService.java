package com.devflow.apiclient.service;

import com.devflow.activity.ActivityService;
import com.devflow.apiclient.domain.ApiCollection;
import com.devflow.apiclient.domain.ApiFolder;
import com.devflow.apiclient.domain.ApiRequest;
import com.devflow.apiclient.dto.ApiDtos.CollectionDto;
import com.devflow.apiclient.dto.ApiDtos.CollectionRequest;
import com.devflow.apiclient.dto.ApiDtos.CollectionTreeDto;
import com.devflow.apiclient.dto.ApiDtos.CreateFolderRequest;
import com.devflow.apiclient.dto.ApiDtos.FolderDto;
import com.devflow.apiclient.dto.ApiDtos.RequestDto;
import com.devflow.apiclient.dto.ApiDtos.SaveRequestRequest;
import com.devflow.apiclient.dto.ApiDtos.UpdateFolderRequest;
import com.devflow.apiclient.repository.ApiCollectionRepository;
import com.devflow.apiclient.repository.ApiFolderRepository;
import com.devflow.apiclient.repository.ApiRequestRepository;
import com.devflow.common.error.ApiException;
import com.devflow.common.web.KeyValue;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.service.WorkspaceAccessService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Collections, folders and saved requests of the API Workspace. */
@Service
public class CollectionService {

    private final ApiCollectionRepository collections;
    private final ApiFolderRepository folders;
    private final ApiRequestRepository requests;
    private final WorkspaceAccessService access;
    private final ActivityService activity;

    public CollectionService(ApiCollectionRepository collections, ApiFolderRepository folders,
                             ApiRequestRepository requests, WorkspaceAccessService access, ActivityService activity) {
        this.collections = collections;
        this.folders = folders;
        this.requests = requests;
        this.access = access;
        this.activity = activity;
    }

    // ---------------------------------------------------------------- collections

    @Transactional(readOnly = true)
    public List<CollectionDto> list(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        List<ApiCollection> all = collections.findByWorkspaceIdOrderByNameAsc(workspaceId);
        Map<UUID, Long> counts = new HashMap<>();
        if (!all.isEmpty()) {
            requests.countByCollectionIds(all.stream().map(ApiCollection::getId).toList())
                    .forEach(r -> counts.put((UUID) r[0], (Long) r[1]));
        }
        return all.stream().map(c -> toDto(c, counts.getOrDefault(c.getId(), 0L))).toList();
    }

    @Transactional
    public CollectionDto create(UUID workspaceId, UUID userId, CollectionRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        ApiCollection c = new ApiCollection();
        c.setWorkspaceId(workspaceId);
        c.setName(uniqueName(workspaceId, request.name().trim()));
        c.setDescription(request.description());
        c.setCreatedBy(userId);
        collections.save(c);
        activity.record(workspaceId, null, userId, "api_collection.created", "API_COLLECTION", c.getId(),
                "Created API collection \"" + c.getName() + "\"");
        return toDto(c, 0);
    }

    @Transactional
    public CollectionDto update(UUID workspaceId, UUID collectionId, UUID userId, CollectionRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        ApiCollection c = loadCollection(workspaceId, collectionId);
        String name = request.name().trim();
        if (!name.equalsIgnoreCase(c.getName()) && collections.existsByWorkspaceIdAndNameIgnoreCase(workspaceId, name)) {
            throw ApiException.conflict("A collection with this name already exists");
        }
        c.setName(name);
        c.setDescription(request.description());
        return toDto(c, requests.countByCollectionId(collectionId));
    }

    @Transactional
    public void delete(UUID workspaceId, UUID collectionId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        ApiCollection c = loadCollection(workspaceId, collectionId);
        collections.delete(c);
        activity.record(workspaceId, null, userId, "api_collection.deleted", "API_COLLECTION", collectionId,
                "Deleted API collection \"" + c.getName() + "\"");
    }

    @Transactional(readOnly = true)
    public CollectionTreeDto tree(UUID workspaceId, UUID collectionId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        ApiCollection c = loadCollection(workspaceId, collectionId);
        return new CollectionTreeDto(c.getId(), c.getName(), c.getDescription(),
                folders.findByCollectionIdOrderByPositionAscNameAsc(collectionId).stream().map(CollectionService::toFolderDto).toList(),
                requests.findByCollectionIdOrderByPositionAscNameAsc(collectionId).stream().map(CollectionService::toRequestDto).toList());
    }

    // ---------------------------------------------------------------- folders

    @Transactional
    public FolderDto createFolder(UUID workspaceId, UUID collectionId, UUID userId, CreateFolderRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        loadCollection(workspaceId, collectionId);
        if (request.parentFolderId() != null) {
            loadFolder(collectionId, request.parentFolderId());
        }
        ApiFolder f = new ApiFolder();
        f.setCollectionId(collectionId);
        f.setParentFolderId(request.parentFolderId());
        f.setName(request.name().trim());
        folders.save(f);
        return toFolderDto(f);
    }

    @Transactional
    public FolderDto updateFolder(UUID workspaceId, UUID collectionId, UUID folderId, UUID userId,
                                  UpdateFolderRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        loadCollection(workspaceId, collectionId);
        ApiFolder f = loadFolder(collectionId, folderId);
        if (request.name() != null && !request.name().isBlank()) {
            f.setName(request.name().trim());
        }
        if (Boolean.TRUE.equals(request.moveToRoot())) {
            f.setParentFolderId(null);
        } else if (request.parentFolderId() != null) {
            if (isSelfOrDescendant(collectionId, folderId, request.parentFolderId())) {
                throw ApiException.badRequest("A folder cannot be moved into itself or one of its sub-folders");
            }
            loadFolder(collectionId, request.parentFolderId());
            f.setParentFolderId(request.parentFolderId());
        }
        return toFolderDto(f);
    }

    @Transactional
    public void deleteFolder(UUID workspaceId, UUID collectionId, UUID folderId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        loadCollection(workspaceId, collectionId);
        folders.delete(loadFolder(collectionId, folderId)); // sub-folders and requests cascade in the DB
    }

    // ---------------------------------------------------------------- requests

    @Transactional(readOnly = true)
    public RequestDto getRequest(UUID workspaceId, UUID collectionId, UUID requestId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.VIEWER);
        loadCollection(workspaceId, collectionId);
        return toRequestDto(loadRequest(collectionId, requestId));
    }

    @Transactional
    public RequestDto createRequest(UUID workspaceId, UUID collectionId, UUID userId, SaveRequestRequest body) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        loadCollection(workspaceId, collectionId);
        ApiRequest r = new ApiRequest();
        r.setCollectionId(collectionId);
        r.setPosition(requests.maxPosition(collectionId) + 1);
        apply(r, collectionId, body);
        requests.save(r);
        return toRequestDto(r);
    }

    @Transactional
    public RequestDto updateRequest(UUID workspaceId, UUID collectionId, UUID requestId, UUID userId,
                                    SaveRequestRequest body) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        loadCollection(workspaceId, collectionId);
        ApiRequest r = loadRequest(collectionId, requestId);
        apply(r, collectionId, body);
        return toRequestDto(r);
    }

    @Transactional
    public void deleteRequest(UUID workspaceId, UUID collectionId, UUID requestId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        loadCollection(workspaceId, collectionId);
        requests.delete(loadRequest(collectionId, requestId));
    }

    // ---------------------------------------------------------------- helpers

    private void apply(ApiRequest r, UUID collectionId, SaveRequestRequest body) {
        if (body.folderId() != null) {
            loadFolder(collectionId, body.folderId());
        }
        r.setFolderId(body.folderId());
        r.setName(body.name().trim());
        r.setMethod(body.method());
        r.setUrl(body.url().trim());
        r.setHeaders(clean(body.headers()));
        r.setQueryParams(clean(body.queryParams()));
        r.setBody(body.body());
        r.setBodyType(body.bodyType() == null ? ApiRequest.BodyType.NONE : body.bodyType());
        r.setDescription(body.description());
    }

    static List<KeyValue> clean(List<KeyValue> list) {
        if (list == null) {
            return new ArrayList<>();
        }
        return new ArrayList<>(list.stream()
                .filter(kv -> kv != null && kv.key() != null && !kv.key().isBlank())
                .map(kv -> new KeyValue(kv.key().trim(), kv.value() == null ? "" : kv.value(), kv.isEnabled()))
                .toList());
    }

    private boolean isSelfOrDescendant(UUID collectionId, UUID folderId, UUID candidateParent) {
        Map<UUID, UUID> parentOf = new HashMap<>();
        folders.findByCollectionIdOrderByPositionAscNameAsc(collectionId)
                .forEach(f -> parentOf.put(f.getId(), f.getParentFolderId()));
        UUID cur = candidateParent;
        int guard = 0;
        while (cur != null && guard++ < 1000) {
            if (cur.equals(folderId)) {
                return true;
            }
            cur = parentOf.get(cur);
        }
        return false;
    }

    private String uniqueName(UUID workspaceId, String base) {
        if (!collections.existsByWorkspaceIdAndNameIgnoreCase(workspaceId, base)) {
            return base;
        }
        for (int i = 2; i < 1000; i++) {
            String candidate = base + " (" + i + ")";
            if (candidate.length() <= 120 && !collections.existsByWorkspaceIdAndNameIgnoreCase(workspaceId, candidate)) {
                return candidate;
            }
        }
        throw ApiException.conflict("A collection with this name already exists");
    }

    public ApiCollection loadCollection(UUID workspaceId, UUID collectionId) {
        return collections.findByIdAndWorkspaceId(collectionId, workspaceId)
                .orElseThrow(() -> ApiException.notFound("Collection"));
    }

    private ApiFolder loadFolder(UUID collectionId, UUID folderId) {
        return folders.findByIdAndCollectionId(folderId, collectionId).orElseThrow(() -> ApiException.notFound("Folder"));
    }

    private ApiRequest loadRequest(UUID collectionId, UUID requestId) {
        return requests.findByIdAndCollectionId(requestId, collectionId).orElseThrow(() -> ApiException.notFound("Request"));
    }

    // used by import
    ApiCollection newCollection(UUID workspaceId, UUID userId, String name, String description) {
        ApiCollection c = new ApiCollection();
        c.setWorkspaceId(workspaceId);
        c.setName(uniqueName(workspaceId, name == null || name.isBlank() ? "Imported collection" : name.trim()));
        c.setDescription(description);
        c.setCreatedBy(userId);
        return collections.save(c);
    }

    private static CollectionDto toDto(ApiCollection c, long count) {
        return new CollectionDto(c.getId(), c.getName(), c.getDescription(), count, c.getCreatedAt(), c.getUpdatedAt());
    }

    static FolderDto toFolderDto(ApiFolder f) {
        return new FolderDto(f.getId(), f.getParentFolderId(), f.getName(), f.getPosition());
    }

    static RequestDto toRequestDto(ApiRequest r) {
        return new RequestDto(r.getId(), r.getCollectionId(), r.getFolderId(), r.getName(), r.getMethod(), r.getUrl(),
                r.getHeaders(), r.getQueryParams(), r.getBody(), r.getBodyType(), r.getDescription(), r.getPosition(),
                r.getCreatedAt(), r.getUpdatedAt());
    }
}
