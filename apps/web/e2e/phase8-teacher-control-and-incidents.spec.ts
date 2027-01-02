import { expect, test } from '@playwright/test';
import { ISSUED_PASSWORD, setOwnPassword } from './accounts';

const BASE_URL = process.env.E2E_BASE_URL ?? 'http://localhost';
const SCREENSHOT_DIR = process.env.E2E_SCREENSHOT_DIR;

function parseClockToSeconds(text: string): number {
  const parts = text.trim().split(':').map((p) => Number(p));
  if (parts.length === 3) return parts[0]! * 3600 + parts[1]! * 60 + parts[2]!;
  if (parts.length === 2) return parts[0]! * 60 + parts[1]!;
  return 0;
}

test.describe('Phase 8 E2E — Teacher Exam Control Center, Student Realtime Commands & Incident Lifecycle', () => {
  test.setTimeout(60_000);
  test('teacher extends time (+5m), pauses/resumes with deadline compensation, requests reverification, and resolves incident from OPEN to CLOSED', async ({
    browser,
    request,
  }) => {
    const suffix = `${Date.now().toString().slice(-6)}${Math.floor(Math.random() * 90 + 10)}`;
    const teacherUsername = `gv8_e2e_${suffix}`;
    const studentUsername = `sv8_e2e_${suffix}`;
    const pass = 'Pass@123456';
    const sessionCode = `CA8-${suffix}`;

    // 1. Seed Subject, Question, Published Exam, Teacher, Student, LIVE Session
    const adminLogin = await request.post(`${BASE_URL}/api/v1/auth/login`, {
      data: { username: 'admin', password: 'Admin@123456', deviceFingerprint: 'pw-phase8' },
    });
    expect(adminLogin.ok()).toBeTruthy();
    const { accessToken: adminToken } = (await adminLogin.json()) as { accessToken: string };
    const auth = { Authorization: `Bearer ${adminToken}` };

    const orgId = ((await (await request.post(`${BASE_URL}/api/v1/organizations`, {
      headers: auth,
      data: { code: `O8E-${suffix}`, name: `Org P8 ${suffix}` },
    })).json()) as { id: string }).id;

    const deptId = ((await (await request.post(`${BASE_URL}/api/v1/departments`, {
      headers: auth,
      data: { organizationId: orgId, code: `D8E-${suffix}`, name: `Dept P8 ${suffix}` },
    })).json()) as { id: string }).id;

    const subjectId = ((await (await request.post(`${BASE_URL}/api/v1/subjects`, {
      headers: auth,
      data: { departmentId: deptId, code: `S8E-${suffix}`, name: `Subj P8 ${suffix}`, credits: 3 },
    })).json()) as { id: string }).id;

    await request.post(`${BASE_URL}/api/v1/users`, {
      headers: auth,
      data: {
        username: teacherUsername,
        email: `${teacherUsername}@examguard.local`,
        fullName: `Giảng viên P8 ${suffix}`,
        password: ISSUED_PASSWORD,
        roleCodes: ['TEACHER'],
      },
    });
    await setOwnPassword(request, BASE_URL, teacherUsername, pass);

    const studentId = ((await (await request.post(`${BASE_URL}/api/v1/users`, {
      headers: auth,
      data: {
        username: studentUsername,
        email: `${studentUsername}@examguard.local`,
        fullName: `Thí sinh P8 ${suffix}`,
        studentOrStaffCode: `SV8${suffix}`,
        password: ISSUED_PASSWORD,
        roleCodes: ['STUDENT'],
      },
    })).json()) as { id: string }).id;
    await setOwnPassword(request, BASE_URL, studentUsername, pass);

    const teacherLogin = await request.post(`${BASE_URL}/api/v1/auth/login`, {
      data: { username: teacherUsername, password: pass, deviceFingerprint: 'pw-phase8-t' },
    });
    const { accessToken: teacherToken } = (await teacherLogin.json()) as { accessToken: string };
    const teacherAuth = { Authorization: `Bearer ${teacherToken}` };

    const policyId = ((await (await request.post(`${BASE_URL}/api/v1/exam-policies`, {
      headers: teacherAuth,
      data: {
        name: `Control Policy E2E ${suffix}`,
        allowBackNavigation: true,
        allowReviewBeforeSubmit: true,
        requireFaceVerification: false,
        requireLiveness: false,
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
      headers: teacherAuth,
      data: {
        subjectId,
        questionType: 'SINGLE_CHOICE',
        difficulty: 'EASY',
        points: 10,
        contentText: `Câu 1 P8 ${suffix}: Máy chủ có toàn quyền quản lý đồng hồ thi không?`,
        options: [
          { labelText: 'Có, Server-authoritative', correct: true },
          { labelText: 'Không', correct: false },
        ],
      },
    })).json()) as { id: string }).id;

    const examId = ((await (await request.post(`${BASE_URL}/api/v1/exams`, {
      headers: teacherAuth,
      data: {
        subjectId,
        code: `EX8E-${suffix}`,
        title: `Đề P8 E2E ${suffix}`,
        durationMinutes: 20,
        passingScore: 5,
        shuffleQuestions: false,
        shuffleOptions: false,
        variantCount: 1,
        policyId,
        questionItems: [{ questionId: q1Id, points: 10 }],
      },
    })).json()) as { id: string }).id;

    const published = (await (await request.post(`${BASE_URL}/api/v1/exams/${examId}/publish`, {
      headers: teacherAuth,
      data: { reason: 'Phát hành đề Phase 8 E2E' },
    })).json()) as { activeVersion: { id: string } };

    const now = Date.now();
    const sessionRes = (await (await request.post(`${BASE_URL}/api/v1/sessions`, {
      headers: teacherAuth,
      data: {
        examVersionId: published.activeVersion.id,
        code: sessionCode,
        title: `Ca thi Điều hành ${suffix}`,
        checkinOpenAt: new Date(now - 5 * 60_000).toISOString(),
        startsAt: new Date(now - 60_000).toISOString(),
        endsAt: new Date(now + 90 * 60_000).toISOString(),
        durationMinutes: 20,
        gracePeriodSeconds: 30,
        maxAttempts: 1,
        studentIds: [studentId],
      },
    })).json()) as { summary: { id: string } };
    const sessionId = sessionRes.summary.id;

    for (const targetStatus of ['SCHEDULED', 'READY', 'LIVE']) {
      const tr = await request.post(`${BASE_URL}/api/v1/sessions/${sessionId}/transition`, {
        headers: teacherAuth,
        data: { targetStatus },
      });
      expect(tr.ok()).toBeTruthy();
    }

    // Student enters & starts attempt so ExamShell opens directly with live timer & STOMP control subscription
    const stLoginRes = await request.post(`${BASE_URL}/api/v1/auth/login`, {
      data: { username: studentUsername, password: pass, deviceFingerprint: 'pw-st8' },
    });
    expect(stLoginRes.ok(), await stLoginRes.text()).toBeTruthy();
    const stLogin = (await stLoginRes.json()) as { accessToken: string };
    const stAuth = { Authorization: `Bearer ${stLogin.accessToken}` };
    const enteredRes = await request.post(`${BASE_URL}/api/v1/sessions/${sessionId}/attempts/enter`, {
      headers: stAuth,
      data: { deviceFingerprint: 'pw-st8' },
    });
    expect(enteredRes.ok(), await enteredRes.text()).toBeTruthy();
    const entered = (await enteredRes.json()) as { attemptId: string };
    const attemptId = entered.attemptId;
    const started = await request.post(`${BASE_URL}/api/v1/attempts/${attemptId}/start`, {
      headers: stAuth,
      data: { deviceFingerprint: 'pw-st8' },
    });
    expect(started.ok(), await started.text()).toBeTruthy();

    // 2. Launch 2 parallel browser contexts: Teacher & Student
    const teacherCtx = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    const studentCtx = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    const teacherPage = await teacherCtx.newPage();
    const studentPage = await studentCtx.newPage();

    try {
      // Login Student & open live ExamShell workspace
      await studentPage.goto(`${BASE_URL}/login`);
      await studentPage.getByLabel('Tài khoản hoặc email').fill(studentUsername);
      await studentPage.getByLabel('Mật khẩu').fill(pass);
      await studentPage.getByRole('button', { name: 'Đăng nhập' }).click();
      await expect(studentPage).toHaveURL(/\/student\/sessions/);
      await studentPage.goto(`${BASE_URL}/student/attempts/${attemptId}`);
      await expect(studentPage.getByText('Câu 1 / 1')).toBeVisible({ timeout: 10_000 });

      // Wait briefly for student STOMP subscription to connect
      await studentPage.waitForTimeout(1000);

      // Login Teacher & open Control Center
      await teacherPage.goto(`${BASE_URL}/login`);
      await teacherPage.getByLabel('Tài khoản hoặc email').fill(teacherUsername);
      await teacherPage.getByLabel('Mật khẩu').fill(pass);
      await teacherPage.getByRole('button', { name: 'Đăng nhập' }).click();
      await expect(teacherPage).toHaveURL(/\/teacher\//, { timeout: 10_000 });
      await teacherPage.goto(`${BASE_URL}/teacher/sessions/${sessionId}/control`);
      await expect(teacherPage.getByText(`Điều hành · ${sessionCode}`)).toBeVisible({ timeout: 10_000 });
      await expect(teacherPage.getByText(`Thí sinh P8 ${suffix}`)).toBeVisible({ timeout: 10_000 });

      if (SCREENSHOT_DIR) {
        await teacherPage.screenshot({ path: `${SCREENSHOT_DIR}/phase8-control-center-1440.png` });
      }

      // 3. Teacher extends +5 minutes -> Student clock increases ~5 minutes immediately WITHOUT F5
      const clockLocator = studentPage.getByLabel('Thời gian còn lại');
      const clockBefore = parseClockToSeconds((await clockLocator.textContent()) ?? '00:00');
      expect(clockBefore).toBeGreaterThan(15 * 60);

      await teacherPage.getByRole('button', { name: '+Giờ' }).click();
      await teacherPage.getByLabel('Số phút gia hạn (1 - 180)').fill('5');
      await teacherPage.getByLabel('Lý do gia hạn').fill('Bù thời gian gián đoạn mạng LAN');
      await teacherPage.getByRole('button', { name: 'Xác nhận gia hạn' }).click();
      await expect(teacherPage.getByText('Đã gia hạn thêm 5 phút.')).toBeVisible({ timeout: 10_000 });

      await expect
        .poll(async () => parseClockToSeconds((await clockLocator.textContent()) ?? '00:00'), {
          timeout: 10_000,
        })
        .toBeGreaterThanOrEqual(clockBefore + 240);

      // 4. Teacher Pauses attempt -> Student sees paused banner immediately -> Teacher Resumes -> Student unlocks
      await teacherPage.getByRole('button', { name: 'Dừng', exact: true }).click();
      await teacherPage.getByLabel('Lý do thực hiện').fill('Kiểm tra kỹ thuật thiết bị thí sinh');
      await teacherPage.getByRole('button', { name: 'Tạm dừng', exact: true }).click();
      await expect(teacherPage.getByText('Đã tạm dừng bài thi của thí sinh.')).toBeVisible({ timeout: 10_000 });

      await expect(studentPage.getByTestId('attempt-paused-banner')).toBeVisible({ timeout: 10_000 });
      const clockPaused = parseClockToSeconds((await clockLocator.textContent()) ?? '00:00');
      await studentPage.waitForTimeout(2000);

      await teacherPage.getByRole('button', { name: 'Tiếp tục', exact: true }).click();
      await teacherPage.getByLabel('Lý do thực hiện').fill('Đã hoàn tất kiểm tra, cho tiếp tục');
      await teacherPage.getByRole('button', { name: 'Tiếp tục', exact: true }).last().click();
      await expect(teacherPage.getByText('Đã cho thí sinh tiếp tục làm bài.')).toBeVisible({ timeout: 10_000 });

      await expect(studentPage.getByTestId('attempt-paused-banner')).toBeHidden({ timeout: 10_000 });
      const clockAfterResume = parseClockToSeconds((await clockLocator.textContent()) ?? '00:00');
      // Deadline was compensated so student didn't lose the paused time
      expect(clockAfterResume).toBeGreaterThanOrEqual(clockPaused - 3);

      // 5. Teacher opens Student Drawer and requests Reverification -> Student sees Reverification Dialog immediately
      await teacherPage.getByRole('button', { name: 'Điều hành', exact: true }).click();
      await expect(teacherPage.getByRole('button', { name: 'Yêu cầu xác thực lại' })).toBeVisible({ timeout: 10_000 });
      await teacherPage.getByRole('button', { name: 'Yêu cầu xác thực lại' }).click();
      await teacherPage.getByLabel('Lý do thực hiện').fill('Kiểm tra danh tính giữa giờ theo quy trình');
      await teacherPage.getByRole('button', { name: 'Gửi yêu cầu' }).click();
      await expect(teacherPage.getByText('Đã gửi yêu cầu xác thực lại tới thí sinh.')).toBeVisible({ timeout: 10_000 });

      await expect(studentPage.getByTestId('reverify-dialog-body')).toBeVisible({ timeout: 10_000 });
      // Closing the dialog must not make the request disappear: it stays open until a real face check settles it
      await studentPage.getByRole('dialog').getByRole('button', { name: 'Để sau' }).click();
      await expect(studentPage.getByTestId('reverify-dialog-body')).toBeHidden();
      await expect(studentPage.getByTestId('reverify-banner')).toBeVisible();

      // A student without a working camera is checked in person: the proctor closes the request with a reason
      await teacherPage.getByRole('button', { name: 'Đã kiểm tra trực tiếp' }).click();
      await teacherPage.getByLabel('Lý do thực hiện').fill('Đã đối chiếu thẻ sinh viên tại phòng thi');
      await teacherPage.getByRole('button', { name: 'Xác nhận', exact: true }).click();
      await expect(teacherPage.getByText('Đã xác nhận danh tính của thí sinh.')).toBeVisible({ timeout: 10_000 });
      await expect(studentPage.getByTestId('reverify-banner')).toBeHidden({ timeout: 10_000 });
      await expect(teacherPage.getByRole('button', { name: 'Yêu cầu xác thực lại' })).toBeVisible({ timeout: 10_000 });

      // Close Drawer on teacher side
      await teacherPage.keyboard.press('Escape');

      // 6. Teacher processes an Incident from OPEN -> IN_PROGRESS -> RESOLVED -> CLOSED
      await teacherPage.getByRole('link', { name: 'Sự cố', exact: true }).click();
      await expect(teacherPage).toHaveURL(/\/teacher\/incidents/);
      await teacherPage.getByRole('button', { name: 'Tạo sự cố' }).click();
      await teacherPage.getByLabel('Ca thi').selectOption(sessionId);
      const incTitle = `Sự cố mạng LAN P8 ${suffix}`;
      await teacherPage.getByLabel('Tóm tắt sự cố').fill(incTitle);
      await teacherPage.getByRole('button', { name: 'Tạo sự cố' }).last().click();
      await expect(teacherPage.getByText('Đã tạo sự cố mới.')).toBeVisible({ timeout: 10_000 });

      if (SCREENSHOT_DIR) {
        await teacherPage.screenshot({ path: `${SCREENSHOT_DIR}/phase8-incidents-1440.png` });
      }

      // Walk OPEN -> IN_PROGRESS -> RESOLVED -> CLOSED inside the opened Incident Drawer
      const transitions: { status: 'IN_PROGRESS' | 'RESOLVED' | 'CLOSED'; label: string }[] = [
        { status: 'IN_PROGRESS', label: 'Đang xử lý' },
        { status: 'RESOLVED', label: 'Đã khắc phục' },
        { status: 'CLOSED', label: 'Đã đóng' },
      ];
      for (const t of transitions) {
        await teacherPage.getByLabel('Trạng thái tiếp theo').selectOption(t.status);
        await teacherPage
          .getByLabel('Ghi chú xác nhận (tối thiểu 5 ký tự)')
          .fill(`Chuyển sự cố sang ${t.status} theo quy trình`);
        await teacherPage.getByRole('button', { name: 'Cập nhật trạng thái' }).click();
        await expect(teacherPage.getByRole('dialog').getByText(t.label, { exact: true }).first()).toBeVisible({
          timeout: 10_000,
        });
      }

      // Verify Notification Bell works cleanly
      await teacherPage.keyboard.press('Escape');
      await teacherPage.getByRole('button', { name: 'Thông báo', exact: true }).click();
      await expect(teacherPage.getByRole('dialog', { name: 'Danh sách thông báo' })).toBeVisible({ timeout: 5_000 });
    } finally {
      await teacherCtx.close();
      await studentCtx.close();
    }
  });
});
