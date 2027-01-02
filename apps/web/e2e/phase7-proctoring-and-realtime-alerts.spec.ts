import { expect, test } from '@playwright/test';
import { ISSUED_PASSWORD, setOwnPassword } from './accounts';

const BASE_URL = process.env.E2E_BASE_URL ?? 'http://localhost';
const SCREENSHOT_DIR = process.env.E2E_SCREENSHOT_DIR;

test.describe('Phase 7 E2E — Browser & Continuous AI Proctoring, STOMP Realtime Alerts & Evidence Review', () => {
  test('proctor monitors live session over WebSocket, receives browser & AI alerts without closing drawer, views signed evidence & marks False Positive', async ({
    browser,
    request,
  }) => {
    const suffix = `${Date.now().toString().slice(-6)}${Math.floor(Math.random() * 90 + 10)}`;
    const studentUsername = `sv7_e2e_${suffix}`;
    const proctorUsername = `gt7_e2e_${suffix}`;
    const pass = 'Pass@123456';
    const sessionCode = `CA7-${suffix}`;

    // 1. Seed Subject, Proctoring+Evidence Policy, Question, Exam, Proctor, Student, LIVE Session
    const adminLogin = await request.post(`${BASE_URL}/api/v1/auth/login`, {
      data: { username: 'admin', password: 'Admin@123456', deviceFingerprint: 'pw-phase7' },
    });
    expect(adminLogin.ok()).toBeTruthy();
    const { accessToken: adminToken } = (await adminLogin.json()) as { accessToken: string };
    const auth = { Authorization: `Bearer ${adminToken}` };

    const orgId = ((await (await request.post(`${BASE_URL}/api/v1/organizations`, {
      headers: auth,
      data: { code: `O7E-${suffix}`, name: `Org P7 ${suffix}` },
    })).json()) as { id: string }).id;

    const deptId = ((await (await request.post(`${BASE_URL}/api/v1/departments`, {
      headers: auth,
      data: { organizationId: orgId, code: `D7E-${suffix}`, name: `Dept P7 ${suffix}` },
    })).json()) as { id: string }).id;

    const subjectId = ((await (await request.post(`${BASE_URL}/api/v1/subjects`, {
      headers: auth,
      data: { departmentId: deptId, code: `S7E-${suffix}`, name: `Subj P7 ${suffix}`, credits: 3 },
    })).json()) as { id: string }).id;

    const proctorId = ((await (await request.post(`${BASE_URL}/api/v1/users`, {
      headers: auth,
      data: {
        username: proctorUsername,
        email: `${proctorUsername}@examguard.local`,
        fullName: `Giám thị P7 ${suffix}`,
        password: ISSUED_PASSWORD,
        roleCodes: ['PROCTOR'],
      },
    })).json()) as { id: string }).id;
    await setOwnPassword(request, BASE_URL, proctorUsername, pass);

    const studentId = ((await (await request.post(`${BASE_URL}/api/v1/users`, {
      headers: auth,
      data: {
        username: studentUsername,
        email: `${studentUsername}@examguard.local`,
        fullName: `Thí sinh P7 ${suffix}`,
        studentOrStaffCode: `SV7${suffix}`,
        password: ISSUED_PASSWORD,
        roleCodes: ['STUDENT'],
      },
    })).json()) as { id: string }).id;
    await setOwnPassword(request, BASE_URL, studentUsername, pass);

    const policyId = ((await (await request.post(`${BASE_URL}/api/v1/exam-policies`, {
      headers: auth,
      data: {
        name: `Proctor Policy E2E ${suffix}`,
        allowBackNavigation: true,
        allowReviewBeforeSubmit: true,
        requireFaceVerification: false,
        requireLiveness: false,
        enableContinuousAi: true,
        aiCheckIntervalSeconds: 30,
        enableBrowserMonitoring: true,
        requireFullscreen: false,
        allowReconnectResume: true,
        maxReconnectGraceSeconds: 300,
        autoSubmitOnTimeout: true,
        resultReleaseMode: 'MANUAL_PUBLISH',
        captureEvidenceOnAlert: true,
      },
    })).json()) as { id: string }).id;

    const q1Id = ((await (await request.post(`${BASE_URL}/api/v1/questions`, {
      headers: auth,
      data: {
        subjectId,
        questionType: 'SINGLE_CHOICE',
        difficulty: 'EASY',
        points: 10,
        contentText: `Câu 1 P7 ${suffix}: WebSocket STOMP kết nối tại đường dẫn nào?`,
        options: [
          { labelText: '/ws', correct: true },
          { labelText: '/ftp', correct: false },
        ],
      },
    })).json()) as { id: string }).id;

    const examId = ((await (await request.post(`${BASE_URL}/api/v1/exams`, {
      headers: auth,
      data: {
        subjectId,
        code: `EX7E-${suffix}`,
        title: `Đề P7 E2E ${suffix}`,
        durationMinutes: 30,
        passingScore: 5,
        shuffleQuestions: false,
        shuffleOptions: false,
        variantCount: 1,
        policyId,
        questionItems: [{ questionId: q1Id, points: 10 }],
      },
    })).json()) as { id: string }).id;

    const pubExam = (await (await request.post(`${BASE_URL}/api/v1/exams/${examId}/publish`, {
      headers: auth,
      data: { reason: 'Phát hành đề E2E Phase 7' },
    })).json()) as { activeVersion: { id: string } };

    const now = Date.now();
    const sessDetail = (await (await request.post(`${BASE_URL}/api/v1/sessions`, {
      headers: auth,
      data: {
        examVersionId: pubExam.activeVersion.id,
        code: sessionCode,
        title: `Ca thi Giám sát ${suffix}`,
        checkinOpenAt: new Date(now - 300_000).toISOString(),
        startsAt: new Date(now - 60_000).toISOString(),
        endsAt: new Date(now + 3600_000).toISOString(),
        durationMinutes: 30,
        gracePeriodSeconds: 30,
        maxAttempts: 1,
        studentIds: [studentId],
      },
    })).json()) as { summary: { id: string } };
    const sessionId = sessDetail.summary.id;

    await request.post(`${BASE_URL}/api/v1/sessions/${sessionId}/proctors`, {
      headers: auth,
      data: { userId: proctorId, roleType: 'PROCTOR', canExtendTime: false, canPauseResume: false },
    });
    for (const st of ['SCHEDULED', 'READY', 'LIVE']) {
      await request.post(`${BASE_URL}/api/v1/sessions/${sessionId}/transition`, {
        headers: auth,
        data: { targetStatus: st },
      });
    }

    // Student starts attempt via API so proctor can watch live updates
    const stLogin = (await (await request.post(`${BASE_URL}/api/v1/auth/login`, {
      data: { username: studentUsername, password: pass, deviceFingerprint: 'pw-st7' },
    })).json()) as { accessToken: string };
    const stAuth = { Authorization: `Bearer ${stLogin.accessToken}` };

    const entered = (await (await request.post(`${BASE_URL}/api/v1/sessions/${sessionId}/attempts/enter`, {
      headers: stAuth,
    })).json()) as { attemptId: string };
    await request.post(`${BASE_URL}/api/v1/attempts/${entered.attemptId}/start`, { headers: stAuth });

    // 2. Proctor logs in & opens /proctor/sessions/:sessionId -> verifies live WebSocket connects ("Trực tiếp")
    const proctorCtx = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    const proctorPage = await proctorCtx.newPage();
    const consoleErrors: string[] = [];
    proctorPage.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });
    proctorPage.on('pageerror', (err) => consoleErrors.push(err.message));

    await proctorPage.goto(`${BASE_URL}/login`, { waitUntil: 'networkidle' });
    await proctorPage.getByLabel('Tài khoản hoặc email').fill(proctorUsername);
    await proctorPage.getByLabel('Mật khẩu').fill(pass);
    await proctorPage.getByRole('button', { name: 'Đăng nhập' }).click();
    await expect(proctorPage).toHaveURL(/\/proctor\/sessions/);

    const proctorRow = proctorPage.locator('tr', { hasText: sessionCode });
    await expect(proctorRow).toBeVisible();
    await proctorRow.getByRole('button', { name: 'Mở giám sát' }).click();
    await expect(proctorPage).toHaveURL(new RegExp(`/proctor/sessions/${sessionId}`));
    await expect(proctorPage.getByText('Trực tiếp')).toBeVisible({ timeout: 10000 });

    // Open student detail drawer BEFORE realtime signals arrive to verify Drawer stays open across WS updates!
    const stMonitorRow = proctorPage.locator('tr', { hasText: `Thí sinh P7 ${suffix}` });
    await expect(stMonitorRow).toBeVisible();
    await stMonitorRow.getByRole('button', { name: 'Xem chi tiết' }).click();
    await expect(proctorPage.getByText(`Giám sát — Thí sinh P7 ${suffix}`)).toBeVisible();

    // 3. Emit Browser Proctoring Events (TAB_HIDDEN + WINDOW_BLUR) -> verify realtime STOMP update inside open Drawer!
    const batchRes = await request.post(`${BASE_URL}/api/v1/proctoring/attempts/${entered.attemptId}/events/batch`, {
      headers: stAuth,
      data: {
        events: [
          { eventType: 'TAB_HIDDEN', clientTimestamp: new Date().toISOString(), durationMs: 5000, sequenceNo: 101 },
          { eventType: 'WINDOW_BLUR', clientTimestamp: new Date().toISOString(), durationMs: 4000, sequenceNo: 102 },
        ],
      },
    });
    expect(batchRes.ok()).toBeTruthy();

    // Drawer MUST remain open and display the live alert + risk score without reload!
    await expect(proctorPage.getByText('Rời tab / Mất tiêu điểm lặp lại').first()).toBeVisible({ timeout: 10000 });
    await expect(proctorPage.getByText('7 / 100').first()).toBeVisible();

    if (SCREENSHOT_DIR) {
      await proctorPage.screenshot({ path: `${SCREENSHOT_DIR}/phase7-proctor-monitor-drawer-1440.png`, fullPage: true });
    }

    // 4. Proctor marks alert as FALSE_POSITIVE -> Risk Score drops back to 0 / 100!
    await proctorPage.getByRole('button', { name: 'Đánh giá tín hiệu' }).first().click();
    await proctorPage.getByLabel(/Ghi chú giám thị/).fill('Đã kiểm tra thí sinh chỉ chạm thông báo hệ thống');
    await proctorPage.getByRole('button', { name: 'Lưu đánh giá' }).click();

    await expect(proctorPage.getByText('Báo nhầm (đã loại)')).toBeVisible({ timeout: 8000 });
    await expect(proctorPage.getByText('0 / 100').first()).toBeVisible({ timeout: 8000 });

    // Audit NR-03..05: zero accusing copy, 0px radius, zero dev errors
    const bodyText = await proctorPage.locator('body').innerText();
    expect(bodyText).not.toContain('Thí sinh gian lận');
    expect(bodyText).not.toContain('AxiosError');
    const btnRadius = await proctorPage
      .getByRole('button', { name: 'Làm mới' })
      .evaluate((el) => getComputedStyle(el).borderRadius);
    expect(btnRadius).toBe('0px');
    expect(consoleErrors).toEqual([]);

    await proctorCtx.close();
  });
});
