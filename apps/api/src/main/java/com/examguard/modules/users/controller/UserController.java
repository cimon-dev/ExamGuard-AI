package com.examguard.modules.users.controller;

import com.examguard.common.dto.PageResponse;
import com.examguard.modules.users.dto.UserDtos.*;
import com.examguard.modules.users.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('USER_READ')")
    public PageResponse<UserResponse> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String role,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return userService.list(q, status, role, page, size);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('USER_READ')")
    public UserResponse getById(@PathVariable UUID id) {
        return userService.getById(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('USER_CREATE')")
    public UserResponse create(@Valid @RequestBody CreateUserRequest request) {
        return userService.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    public UserResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateUserRequest request) {
        return userService.update(id, request);
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAuthority('USER_DISABLE')")
    public UserResponse changeStatus(@PathVariable UUID id, @Valid @RequestBody ChangeUserStatusRequest request) {
        return userService.changeStatus(id, request);
    }

    @PutMapping("/{id}/roles")
    @PreAuthorize("hasAuthority('ROLE_UPDATE')")
    public UserResponse updateRoles(@PathVariable UUID id, @Valid @RequestBody UpdateUserRolesRequest request) {
        return userService.updateRoles(id, request);
    }

    @GetMapping("/{id}/permission-overrides")
    @PreAuthorize("hasAuthority('ROLE_READ')")
    public List<PermissionOverrideResponse> listOverrides(@PathVariable UUID id) {
        return userService.listOverrides(id);
    }

    @PostMapping("/{id}/permission-overrides")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ROLE_UPDATE')")
    public PermissionOverrideResponse addOverride(
            @PathVariable UUID id,
            @Valid @RequestBody CreatePermissionOverrideRequest request
    ) {
        return userService.addOverride(id, request);
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('USER_CREATE')")
    public UserImportResult importUsers(@RequestParam("file") MultipartFile file) {
        return userService.importFile(file);
    }
}

