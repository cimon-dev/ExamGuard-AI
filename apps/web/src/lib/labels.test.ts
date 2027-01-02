import { describe, expect, it } from 'vitest';
import { AUDIT_ACTION_LABELS, deviceName, incidentEventLabel, incidentTypeLabel, labelOf, roleNames } from './labels';

describe('labels', () => {
  it('never lets an unknown code reach the user', () => {
    expect(labelOf(AUDIT_ACTION_LABELS, 'USER_CREATE')).toBe('Tạo tài khoản');
    expect(labelOf(AUDIT_ACTION_LABELS, 'SOME_NEW_CODE')).toBe('Khác');
    expect(labelOf(AUDIT_ACTION_LABELS, null)).toBe('—');
    expect(incidentEventLabel('SOMETHING_ELSE')).toBe('Khác');
  });

  it('names roles, incident steps and devices in plain Vietnamese', () => {
    expect(roleNames(['TEACHER', 'PROCTOR'])).toBe('Giảng viên, Giám thị');
    expect(incidentEventLabel('STATUS_WAITING_TEACHER')).toBe('Chờ giảng viên');
    expect(incidentEventLabel('RECOVERY_REISSUE_EXAM')).toBe('Cấp đề mới');
    expect(deviceName('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36 Edg/131.0')).toBe(
      'Edge trên Windows',
    );
    expect(incidentTypeLabel('DEVICE_ISSUE')).toBe('Sự cố thiết bị / camera');
    expect(incidentTypeLabel('PROCTORING_NO_FACE_PERSISTENT')).toBe('Không thấy khuôn mặt liên tiếp');
    expect(incidentTypeLabel('PROCTORING_SOMETHING_NEW')).toBe('Khác');
    expect(deviceName('Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 CriOS/131.0 Mobile/15E148 Safari/604.1')).toBe(
      'Chrome trên iOS',
    );
    expect(deviceName(null)).toBe('Thiết bị không rõ');
  });
});
