package com.devflow.apiclient.web;

import com.devflow.apiclient.dto.ApiDtos.CollectionDto;
import com.devflow.apiclient.dto.ApiDtos.CollectionRequest;
import com.devflow.apiclient.dto.ApiDtos.CollectionTreeDto;
import com.devflow.apiclient.dto.ApiDtos.CreateFolderRequest;
import com.devflow.apiclient.dto.ApiDtos.FolderDto;
import com.devflow.apiclient.dto.ApiDtos.RequestDto;
import com.devflow.apiclient.dto.ApiDtos.SaveRequestRequest;
import com.devflow.apiclient.dto.ApiDtos.UpdateFolderRequest;
import com.devflow.apiclient.service.CollectionService;
import com.devflow.apiclient.service.CollectionTransferService;
import com.devflow.apiclient.service.CollectionTransferService.ExportDocument;
import com.devflow.common.security.CurrentUser;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/api-collections")
public class ApiCollectionController {

    private final CollectionService service;
    private final CollectionTransferService transfer;

    public ApiCollectionController(CollectionService service, CollectionTransferService transfer) {
        this.service = service;
        this.transfer = transfer;
    }

    @GetMapping
    public List<CollectionDto> list(@PathVariable UUID workspaceId) {
        return service.list(workspaceId, CurrentUser.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CollectionDto create(@PathVariable UUID workspaceId, @Valid @RequestBody CollectionRequest request) {
        return service.create(workspaceId, CurrentUser.id(), request);
    }

    @PostMapping("/import")
    @ResponseStatus(HttpStatus.CREATED)
    public CollectionDto importCollection(@PathVariable UUID workspaceId, @RequestBody JsonNode document) {
        return transfer.importCollection(workspaceId, CurrentUser.id(), document);
    }

    @GetMapping("/{collectionId}")
    public CollectionTreeDto tree(@PathVariable UUID workspaceId, @PathVariable UUID collectionId) {
        return service.tree(workspaceId, collectionId, CurrentUser.id());
    }

    @PutMapping("/{collectionId}")
    public CollectionDto update(@PathVariable UUID workspaceId, @PathVariable UUID collectionId,
                                @Valid @RequestBody CollectionRequest request) {
        return service.update(workspaceId, collectionId, CurrentUser.id(), request);
    }

    @DeleteMapping("/{collectionId}")
    public ResponseEntity<Void> delete(@PathVariable UUID workspaceId, @PathVariable UUID collectionId) {
        service.delete(workspaceId, collectionId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{collectionId}/export")
    public ResponseEntity<ExportDocument> export(@PathVariable UUID workspaceId, @PathVariable UUID collectionId) {
        ExportDocument doc = transfer.export(workspaceId, collectionId, CurrentUser.id());
        String filename = doc.name().replaceAll("[^A-Za-z0-9._-]+", "_") + ".devflow.json";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(doc);
    }

    // ---------- folders ----------

    @PostMapping("/{collectionId}/folders")
    @ResponseStatus(HttpStatus.CREATED)
    public FolderDto createFolder(@PathVariable UUID workspaceId, @PathVariable UUID collectionId,
                                  @Valid @RequestBody CreateFolderRequest request) {
        return service.createFolder(workspaceId, collectionId, CurrentUser.id(), request);
    }

    @PatchMapping("/{collectionId}/folders/{folderId}")
    public FolderDto updateFolder(@PathVariable UUID workspaceId, @PathVariable UUID collectionId,
                                  @PathVariable UUID folderId, @Valid @RequestBody UpdateFolderRequest request) {
        return service.updateFolder(workspaceId, collectionId, folderId, CurrentUser.id(), request);
    }

    @DeleteMapping("/{collectionId}/folders/{folderId}")
    public ResponseEntity<Void> deleteFolder(@PathVariable UUID workspaceId, @PathVariable UUID collectionId,
                                             @PathVariable UUID folderId) {
        service.deleteFolder(workspaceId, collectionId, folderId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }

    // ---------- requests ----------

    @PostMapping("/{collectionId}/requests")
    @ResponseStatus(HttpStatus.CREATED)
    public RequestDto createRequest(@PathVariable UUID workspaceId, @PathVariable UUID collectionId,
                                    @Valid @RequestBody SaveRequestRequest request) {
        return service.createRequest(workspaceId, collectionId, CurrentUser.id(), request);
    }

    @GetMapping("/{collectionId}/requests/{requestId}")
    public RequestDto getRequest(@PathVariable UUID workspaceId, @PathVariable UUID collectionId,
                                 @PathVariable UUID requestId) {
        return service.getRequest(workspaceId, collectionId, requestId, CurrentUser.id());
    }

    @PutMapping("/{collectionId}/requests/{requestId}")
    public RequestDto updateRequest(@PathVariable UUID workspaceId, @PathVariable UUID collectionId,
                                    @PathVariable UUID requestId, @Valid @RequestBody SaveRequestRequest request) {
        return service.updateRequest(workspaceId, collectionId, requestId, CurrentUser.id(), request);
    }

    @DeleteMapping("/{collectionId}/requests/{requestId}")
    public ResponseEntity<Void> deleteRequest(@PathVariable UUID workspaceId, @PathVariable UUID collectionId,
                                              @PathVariable UUID requestId) {
        service.deleteRequest(workspaceId, collectionId, requestId, CurrentUser.id());
        return ResponseEntity.noContent().build();
    }
}
