package com.examguard.modules.face.controller;

import com.examguard.modules.attempts.dto.AttemptDtos.AttemptStateResponse;
import com.examguard.modules.attempts.service.AttemptCommandService;
import com.examguard.modules.face.dto.FaceDtos.*;
import com.examguard.modules.face.service.FaceProfileService;
import com.examguard.modules.face.service.FaceVerificationService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class FaceController {

    private final FaceProfileService faceProfileService;
    private final FaceVerificationService faceVerificationService;
    private final AttemptCommandService attemptCommandService;

    public FaceController(
            FaceProfileService faceProfileService,
            FaceVerificationService faceVerificationService,
            AttemptCommandService attemptCommandService
    ) {
        this.faceProfileService = faceProfileService;
        this.faceVerificationService = faceVerificationService;
        this.attemptCommandService = attemptCommandService;
    }

    @GetMapping("/face/profile/me")
    public FaceProfileResponse getMyProfile() {
        return faceProfileService.getMyProfile();
    }

    @PostMapping("/face/profile/enroll")
    public FaceProfileResponse enrollMyFace(@Valid @RequestBody EnrollFaceRequest req) {
        return faceProfileService.enrollMyFace(req);
    }

    @PostMapping("/face/profile/purge")
    public FaceProfileResponse purgeMyProfile(@Valid @RequestBody PurgeFaceProfileRequest req) {
        return faceProfileService.revokeAndPurgeMyProfile(req.reason());
    }

    @GetMapping("/face/profile/{userId}")
    @PreAuthorize("hasAnyAuthority('USER_READ', 'PROCTORING_READ')")
    public FaceProfileResponse getUserProfile(@PathVariable UUID userId) {
        return faceProfileService.getProfileForUser(userId);
    }

    @PostMapping("/face/profile/{userId}/purge")
    @PreAuthorize("hasAnyAuthority('USER_UPDATE', 'SYSTEM_CONFIG')")
    public FaceProfileResponse adminPurgeProfile(
            @PathVariable UUID userId,
            @Valid @RequestBody PurgeFaceProfileRequest req
    ) {
        return faceProfileService.adminRevokeAndPurgeProfile(userId, req.reason());
    }

    @PostMapping("/face/challenges")
    public FaceChallengeResponse createChallenge(@Valid @RequestBody CreateChallengeRequest req) {
        return faceVerificationService.createChallenge(req);
    }

    @PostMapping("/face/verify")
    public VerifyFaceResponse verifyFace(@Valid @RequestBody VerifyFaceRequest req) {
        return faceVerificationService.verify(req);
    }

    @PostMapping("/attempts/{attemptId}/approve-checkin")
    @PreAuthorize("hasAnyAuthority('PROCTORING_REVIEW', 'ATTEMPT_RESUME')")
    public AttemptStateResponse approveCheckIn(
            @PathVariable UUID attemptId,
            @Valid @RequestBody ApproveCheckInRequest req
    ) {
        return attemptCommandService.approveCheckInManually(attemptId, req.reason());
    }
}
