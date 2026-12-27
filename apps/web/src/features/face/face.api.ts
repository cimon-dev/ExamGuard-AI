import { http } from '@/lib/http';
import type { AttemptState } from '@/features/attempts/attempts.api';

export type FaceProfileStatus = 'NOT_ENROLLED' | 'ACTIVE' | 'REVOKED' | 'PURGED';
export type ChallengeType = 'BLINK' | 'TURN_LEFT' | 'TURN_RIGHT';
export type VerificationDecision =
  | 'VERIFIED'
  | 'NOT_VERIFIED'
  | 'RETRY_REQUIRED'
  | 'MANUAL_REVIEW'
  | 'SERVICE_UNAVAILABLE';

export interface FaceQualityView {
  blur: number;
  brightness: number;
  faceSizeRatio: number;
  passed: boolean;
  reasonCode: string | null;
}

export interface FaceProfileResponse {
  enrolled: boolean;
  status: FaceProfileStatus;
  consentAccepted: boolean;
  consentVersion: string | null;
  consentedAt: string | null;
  modelName: string | null;
  modelVersion: string | null;
  qualityScore: number | null;
  retentionExpiresAt: string | null;
  versionCount: number;
  updatedAt: string | null;
}

export interface FaceChallengeResponse {
  challengeId: string;
  attemptId: string;
  nonce: string;
  challengeType: ChallengeType;
  instruction: string;
  expiresAt: string;
  requiredFrames: number;
}

export interface VerifyFaceResponse {
  verificationLogId: string;
  attemptId: string;
  attemptStatus: string;
  decision: VerificationDecision;
  reasonCode: string | null;
  livenessPassed: boolean | null;
  livenessScore: number | null;
  similarityScore: number | null;
  thresholdUsed: number | null;
  remainingRetries: number;
  fallbackToManualReview: boolean;
  latencyMs: number;
  quality: FaceQualityView | null;
}

export const faceApi = {
  async getMyProfile(): Promise<FaceProfileResponse> {
    return (await http.get<FaceProfileResponse>('/face/profile/me')).data;
  },
  async enrollMyFace(payload: {
    consentAccepted: boolean;
    consentVersion?: string;
    imageBase64: string;
    updateReason?: string;
  }): Promise<FaceProfileResponse> {
    return (await http.post<FaceProfileResponse>('/face/profile/enroll', payload)).data;
  },
  async purgeMyProfile(reason: string): Promise<FaceProfileResponse> {
    return (await http.post<FaceProfileResponse>('/face/profile/purge', { reason })).data;
  },
  async adminPurgeProfile(userId: string, reason: string): Promise<FaceProfileResponse> {
    return (await http.post<FaceProfileResponse>(`/face/profile/${userId}/purge`, { reason })).data;
  },
  async createChallenge(attemptId: string): Promise<FaceChallengeResponse> {
    return (await http.post<FaceChallengeResponse>('/face/challenges', { attemptId })).data;
  },
  async verifyFace(payload: {
    challengeId: string;
    nonce: string;
    attemptId: string;
    framesBase64: string[];
  }): Promise<VerifyFaceResponse> {
    return (await http.post<VerifyFaceResponse>('/face/verify', payload)).data;
  },
  async approveCheckIn(attemptId: string, reason: string): Promise<AttemptState> {
    return (await http.post<AttemptState>(`/attempts/${attemptId}/approve-checkin`, { reason })).data;
  },
};
