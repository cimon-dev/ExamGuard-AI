import { expect, test } from '@playwright/test';
import { ISSUED_PASSWORD, setOwnPassword } from './accounts';

const BASE_URL = process.env.E2E_BASE_URL ?? 'http://localhost';
const SCREENSHOT_DIR = process.env.E2E_SCREENSHOT_DIR;

/**
 * Injects a deterministic canvas-based MediaStream for headless CI/browser E2E
 * so getUserMedia succeeds reliably without requiring a physical USB webcam.
 */
async function installVirtualWebcam(page: import('@playwright/test').Page) {
  await page.addInitScript(() => {
    const createCanvasStream = () => {
      const canvas = document.createElement('canvas');
      canvas.width = 640;
      canvas.height = 480;
      const ctx = canvas.getContext('2d');
      let tick = 0;
      const draw = () => {
        if (!ctx) return;
        tick += 1;
        ctx.fillStyle = '#d8dde6';
        ctx.fillRect(0, 0, 640, 480);
        // Simple high-contrast synthetic portrait silhouette with subtle motion
        ctx.fillStyle = '#334155';
        ctx.beginPath();
        ctx.arc(320 + (tick % 6), 210, 88, 0, Math.PI * 2);
        ctx.fill();
        ctx.fillStyle = '#f8fafc';
        ctx.fillRect(280, 185, 22, 12);
        ctx.fillRect(338, 185, 22, 12);
      };
      draw();
      window.setInterval(draw, 120);
      return canvas.captureStream(15);
    };

    const mediaDevices = navigator.mediaDevices || ({} as MediaDevices);
    Object.defineProperty(mediaDevices, 'getUserMedia', {
      configurable: true,
      value: async () => createCanvasStream(),
    });
    if (!navigator.mediaDevices) {
      Object.defineProperty(navigator, 'mediaDevices', {
        configurable: true,
        value: mediaDevices,
      });
    }
  });
}

test.describe('Phase 6 E2E — Face Enrollment, 3-Step Check-in Wizard & AI Resilience Fallback', () => {
  test('student visits face enrollment & 3-step check-in, experiences friendly fallback and proctor approval into ExamShell', async ({
    page,
    request,
  }) => {
    const consoleErrors: string[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error' && !msg.text().includes('Failed to load resource')) {
        consoleErrors.push(msg.text());
      }
    });
    page.on('pageerror', (err) => consoleErrors.push(err.message));

    await installVirtualWebcam(page);

    const suffix = `${Date.now().toString().slice(-6)}${Math.floor(Math.random() * 90 + 10)}`;
    const studentUsername = `sv6_e2e_${suffix}`;
    const studentPassword = 'Student@123456';
    const sessionCode = `CA6-${suffix}`;

    // 1. Seed Subject, Face-Required Policy, Question, Published Exam, Student, and LIVE Session via API
    const loginRes = await request.post(`${BASE_URL}/api/v1/auth/login`, {
      data: { username: 'admin', password: 'Admin@123456', deviceFingerprint: 'pw-phase6' },
    });
    expect(loginRes.ok()).toBeTruthy();
    const { accessToken: adminToken } = (await loginRes.json()) as { accessToken: string };
    const auth = { Authorization: `Bearer ${adminToken}` };

    const orgId = ((await (await request.post(`${BASE_URL}/api/v1/organizations`, {
      headers: auth,
      data: { code: `O6E-${suffix}`, name: `Org P6 ${suffix}` },
    })).json()) as { id: string }).id;

    const deptId = ((await (await request.post(`${BASE_URL}/api/v1/departments`, {
      headers: auth,
      data: { organizationId: orgId, code: `D6E-${suffix}`, name: `Dept P6 ${suffix}` },
    })).json()) as { id: string }).id;

    const subjectId = ((await (await request.post(`${BASE_URL}/api/v1/subjects`, {
      headers: auth,
      data: { departmentId: deptId, code: `S6E-${suffix}`, name: `Subj P6 ${suffix}`, credits: 3 },
    })).json()) as { id: string }).id;

    const studentId = ((await (await request.post(`${BASE_URL}/api/v1/users`, {
      headers: auth,
      data: {
        username: studentUsername,
        email: `${studentUsername}@examguard.local`,
        fullName: `Thí sinh P6 ${suffix}`,
        studentOrStaffCode: `SV6${suffix}`,
        password: ISSUED_PASSWORD,
        roleCodes: ['STUDENT'],
      },
    })).json()) as { id: string }).id;
    await setOwnPassword(request, BASE_URL, studentUsername, studentPassword);

    const policyId = ((await (await request.post(`${BASE_URL}/api/v1/exam-policies`, {
      headers: auth,
      data: {
        name: `Face Policy E2E ${suffix}`,
        allowBackNavigation: true,
        allowReviewBeforeSubmit: true,
        requireFaceVerification: true,
        requireLiveness: true,
        enableContinuousAi: false,
        aiCheckIntervalSeconds: 45,
        enableBrowserMonitoring: true,
        requireFullscreen: false,
        allowReconnectResume: true,
        maxReconnectGraceSeconds: 300,
        autoSubmitOnTimeout: true,
        resultReleaseMode: 'MANUAL_PUBLISH',
        captureEvidenceOnAlert: false,
      },
    })).json()) as { id: string }).id;

    const q1Id = ((await (await request.post(`${BASE_URL}/api/v1/questions`, {
      headers: auth,
      data: {
        subjectId,
        questionType: 'SINGLE_CHOICE',
        difficulty: 'EASY',
        points: 10,
        contentText: `Câu 1 P6 ${suffix}: AES-256-GCM bảo vệ cả tính bí mật và tính toàn vẹn dữ liệu?`,
        options: [
          { labelText: 'Đúng', correct: true },
          { labelText: 'Sai', correct: false },
        ],
      },
    })).json()) as { id: string }).id;

    const examId = ((await (await request.post(`${BASE_URL}/api/v1/exams`, {
      headers: auth,
      data: {
        subjectId,
        code: `EX6E-${suffix}`,
        title: `Đề P6 E2E ${suffix}`,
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
      data: { reason: 'Phát hành cho E2E Phase 6' },
    })).json()) as { activeVersion: { id: string } };

    const now = Date.now();
    const sessDetail = (await (await request.post(`${BASE_URL}/api/v1/sessions`, {
      headers: auth,
      data: {
        examVersionId: pubExam.activeVersion.id,
        code: sessionCode,
        title: `Ca thi Face Check-in ${suffix}`,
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

    for (const st of ['SCHEDULED', 'READY', 'LIVE']) {
      const tr = await request.post(`${BASE_URL}/api/v1/sessions/${sessionId}/transition`, {
        headers: auth,
        data: { targetStatus: st },
      });
      expect(tr.ok()).toBeTruthy();
    }

    // 2. Student logs in -> navigates to /student/face-profile -> inspects 0px radius & consent UI
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto(`${BASE_URL}/login`, { waitUntil: 'networkidle' });
    await page.getByLabel('Tài khoản hoặc email').fill(studentUsername);
    await page.getByLabel('Mật khẩu').fill(studentPassword);
    await page.getByRole('button', { name: 'Đăng nhập' }).click();
    await expect(page).toHaveURL(/\/student\/sessions/);

    await page.getByRole('link', { name: 'Khuôn mặt mẫu' }).click();
    await expect(page).toHaveURL(/\/student\/face-profile/);
    await expect(page.getByText('Chưa đăng ký')).toBeVisible();
    await expect(page.getByText(/AES-256-GCM/)).toBeVisible();

    // Activate virtual webcam -> test real AI rejection of synthetic non-face image gives clean Vietnamese message (NR-05)
    await page.getByRole('button', { name: 'Bật camera' }).click();
    await page.getByRole('checkbox').check();
    await page.getByRole('button', { name: 'Chụp & Đăng ký khuôn mặt' }).click();
    await expect(page.getByText('Không tìm thấy khuôn mặt. Vui lòng nhìn thẳng vào camera.')).toBeVisible({ timeout: 10000 });

    // Verify 0px radius on primary button
    const enrollBtnRadius = await page
      .getByRole('button', { name: 'Chụp & Đăng ký khuôn mặt' })
      .evaluate((el) => getComputedStyle(el).borderRadius);
    expect(enrollBtnRadius).toBe('0px');

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase6-face-profile-1440.png`, fullPage: true });
    }

    // 3. Student goes to /student/sessions -> clicks "Check-in & Vào thi" -> 3-step check-in wizard (NO admin sidebar)
    await page.getByRole('link', { name: 'Ca thi của tôi' }).click();
    const stRow = page.locator('tr', { hasText: sessionCode });
    await expect(stRow).toBeVisible();
    await stRow.getByRole('button', { name: 'Check-in & Vào thi' }).click();
    await expect(page).toHaveURL(new RegExp(`/student/sessions/${sessionId}/check-in`));

    // Verify NO admin sidebar in check-in wizard
    await expect(page.getByRole('navigation', { name: 'Điều hướng chính' })).toHaveCount(0);
    await expect(page.getByText('1. Quy chế & Đồng ý')).toBeVisible();

    // Step 1: accept rules -> Step 2
    await page.getByRole('checkbox').check();
    await page.getByRole('button', { name: 'Tiếp tục' }).click();
    await expect(page.getByText('Kiểm tra thiết bị & Hồ sơ')).toBeVisible();
    await page.getByRole('button', { name: 'Kiểm tra camera' }).click();
    await expect(page.getByText('Sẵn sàng')).toBeVisible();

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase6-checkin-step2-1440.png`, fullPage: true });
    }

    // Verify security gate: direct API call to start attempt MUST be rejected (403 FACE_VERIFICATION_REQUIRED)
    const stLoginRes = await request.post(`${BASE_URL}/api/v1/auth/login`, {
      data: { username: studentUsername, password: studentPassword, deviceFingerprint: 'pw-phase6-check' },
    });
    const { accessToken: studentToken } = (await stLoginRes.json()) as { accessToken: string };
    const entered = (await (await request.post(`${BASE_URL}/api/v1/sessions/${sessionId}/attempts/enter`, {
      headers: { Authorization: `Bearer ${studentToken}` },
    })).json()) as { attemptId: string; status: string };
    expect(entered.status).toBe('AUTHENTICATING');

    const bypassStart = await request.post(`${BASE_URL}/api/v1/attempts/${entered.attemptId}/start`, {
      headers: { Authorization: `Bearer ${studentToken}` },
    });
    expect(bypassStart.status()).toBe(403);
    const bypassBody = (await bypassStart.json()) as { code: string };
    expect(bypassBody.code).toBe('FACE_VERIFICATION_REQUIRED');

    // 4. Proctor / Teacher manually approves check-in via API -> Student enters ExamShell cleanly!
    const approveRes = await request.post(`${BASE_URL}/api/v1/attempts/${entered.attemptId}/approve-checkin`, {
      headers: auth,
      data: { reason: 'Đối chiếu sinh viên trực tiếp tại phòng máy' },
    });
    expect(approveRes.ok()).toBeTruthy();

    // Reload check-in page -> sees READY -> walks smoothly through Step 2 & Step 3 -> clicks "Bắt đầu làm bài" into ExamShell
    await page.goto(`${BASE_URL}/student/sessions/${sessionId}/check-in`, { waitUntil: 'networkidle' });
    await page.getByRole('checkbox').check();
    await page.getByRole('button', { name: 'Tiếp tục' }).click();
    await expect(page.getByText('Đã phê duyệt')).toBeVisible();
    await page.getByRole('button', { name: 'Tiếp tục xác thực' }).click();
    await expect(page.getByText('Bạn đã hoàn tất check-in và đủ điều kiện vào phòng thi.')).toBeVisible();

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase6-checkin-step3-ready-1440.png`, fullPage: true });
    }

    await page.getByRole('button', { name: 'Bắt đầu làm bài' }).click();
    await expect(page).toHaveURL(new RegExp(`/student/attempts/${entered.attemptId}`));
    await expect(page.getByText(`Câu 1 P6 ${suffix}`)).toBeVisible();

    const bodyText = await page.locator('body').innerText();
    expect(bodyText).not.toContain('AxiosError');
    expect(bodyText).not.toContain('NullPointerException');
    expect(consoleErrors).toEqual([]);
  });
});
