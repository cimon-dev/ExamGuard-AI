package com.examguard.modules.system.controller;

import com.examguard.modules.control.dto.ControlDtos.ReasonRequest;
import com.examguard.modules.system.dto.SystemDtos.*;
import com.examguard.modules.system.service.SystemAdminService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
public class SystemAdminController {

    private final SystemAdminService systemAdminService;

    public SystemAdminController(SystemAdminService systemAdminService) {
        this.systemAdminService = systemAdminService;
    }

    @GetMapping("/settings")
    @PreAuthorize("hasAuthority('SYSTEM_CONFIG')")
    public List<SystemSettingView> listSettings() {
        return systemAdminService.listSettings();
    }

    @PutMapping("/settings/{key}")
    @PreAuthorize("hasAuthority('SYSTEM_CONFIG')")
    public SystemSettingView updateSetting(
            @PathVariable String key,
            @Valid @RequestBody UpdateSettingRequest req
    ) {
        return systemAdminService.updateSetting(key, req);
    }

    @GetMapping("/health")
    @PreAuthorize("hasAnyAuthority('SYSTEM_CONFIG', 'AUDIT_READ')")
    public SystemHealthOverview getHealth() {
        return systemAdminService.getSystemHealth();
    }

    @PostMapping("/retention/run")
    @PreAuthorize("hasAuthority('SYSTEM_CONFIG')")
    public RetentionRunResult runRetentionNow(@Valid @RequestBody ReasonRequest req) {
        return systemAdminService.triggerRetentionNow(req.reason());
    }
}

