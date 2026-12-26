import { expect, test } from '@playwright/test';

const DEV_PREVIEW_URL = process.env.E2E_PREVIEW_URL ?? 'http://localhost:5173/dev/ui-preview';
const SCREENSHOT_DIR = process.env.E2E_SCREENSHOT_DIR;

test.describe('Phase 2 UI Foundation & NR-03/04/05 Browser Audit', () => {
  test('enforces 0px radius, zero shadow, zero overflow, keyboard flows, NR-05 copy and ExamShell on 1440x900 & 1280x720', async ({
    page,
  }) => {
    const consoleErrors: string[] = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });

    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto(DEV_PREVIEW_URL, { waitUntil: 'networkidle' });

    // 1. Verify computed CSS styles: 0px radius, none box-shadow, no horizontal overflow
    const styleAudit = await page.evaluate(() => {
      const elements = Array.from(document.querySelectorAll('button, input, select, textarea, table, aside, header'));
      const nonZeroRadius = elements.filter((el) => {
        const r = getComputedStyle(el).borderRadius;
        return r !== '0px' && r !== '';
      });
      const withShadow = elements.filter((el) => {
        const s = getComputedStyle(el).boxShadow;
        return s !== 'none' && s !== '';
      });
      return {
        checkedCount: elements.length,
        nonZeroRadiusCount: nonZeroRadius.length,
        withShadowCount: withShadow.length,
        overflow1440: document.documentElement.scrollWidth > window.innerWidth,
      };
    });

    expect(styleAudit.checkedCount).toBeGreaterThan(5);
    expect(styleAudit.nonZeroRadiusCount).toBe(0);
    expect(styleAudit.withShadowCount).toBe(0);
    expect(styleAudit.overflow1440).toBe(false);

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase2-table-1440.png`, fullPage: true });
    }

    // 2. DataTable -> Drawer open & Escape close
    await page.getByRole('button', { name: 'Chi tiết' }).first().click();
    await expect(page.getByRole('dialog')).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(page.getByRole('dialog')).toBeHidden();

    // 3. DataTable -> ConfirmActionDialog requires reason, then Escape closes
    await page.getByRole('button', { name: 'Hủy lượt thi' }).first().click();
    await expect(page.getByRole('dialog', { name: 'Hủy hiệu lực lượt thi' })).toBeVisible();
    await page.getByRole('button', { name: 'Xác nhận hủy' }).click();
    await expect(page.getByText('Vui lòng nhập lý do tối thiểu 5 ký tự.')).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(page.getByRole('dialog')).toBeHidden();

    // 4. Form tab -> inline Vietnamese validation errors directly beneath fields
    await page.getByRole('tab', { name: 'Biểu mẫu' }).click();
    await page.getByRole('button', { name: 'Lưu cấu hình ca thi' }).click();
    await expect(page.getByText('Tên ca thi cần tối thiểu 5 ký tự.')).toBeVisible();
    await expect(page.getByText('Vui lòng chọn chính sách giám sát.')).toBeVisible();

    // 5. States & NR-05 Error Mapping tab -> zero dev jargon
    await page.getByRole('tab', { name: 'Trạng thái & Ánh xạ lỗi' }).click();
    const cases: Array<{ btn: string; expected: string }> = [
      { btn: 'Giả lập HTTP 500', expected: 'Hệ thống đang bận. Vui lòng thử lại sau ít phút.' },
      { btn: 'Giả lập Mất mạng', expected: 'Mất kết nối mạng. Bài làm đang được lưu tạm và sẽ tự đồng bộ khi có mạng.' },
      { btn: 'Giả lập Mất quyền (403)', expected: 'Bạn không có quyền thực hiện thao tác này.' },
      {
        btn: 'Giả lập AI gián đoạn (503)',
        expected: 'Hệ thống xác thực khuôn mặt tạm gián đoạn. Vui lòng thử lại hoặc chờ giám thị xác nhận.',
      },
    ];
    for (const c of cases) {
      await page.getByRole('button', { name: c.btn }).click();
      await expect(page.getByText(c.expected).first()).toBeVisible();
      const bodyText = await page.locator('main').innerText();
      expect(bodyText).not.toContain('AxiosError');
      expect(bodyText).not.toContain('Internal Server Error');
      expect(bodyText).not.toContain('ERR_NETWORK');
    }

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase2-states-1440.png`, fullPage: true });
    }

    // 6. ExamShell tab -> zero admin sidebar, honest save states & offline banner
    await page.getByRole('tab', { name: /ExamShell/i }).click();
    await expect(page.getByRole('navigation', { name: 'Điều hướng chính' })).toHaveCount(0);
    await expect(page.getByText('42:18')).toBeVisible();
    await page.getByRole('button', { name: 'Giả lập Chờ đồng bộ' }).click();
    await expect(page.getByText('Chờ đồng bộ', { exact: true })).toBeVisible();
    await page.getByRole('button', { name: 'Giả lập Mất mạng' }).click();
    await expect(page.getByText(/Mất kết nối mạng\. Bài làm đang được lưu tạm/).first()).toBeVisible();

    if (SCREENSHOT_DIR) {
      await page.screenshot({ path: `${SCREENSHOT_DIR}/phase2-examshell-1440.png`, fullPage: true });
    }

    await page.getByRole('button', { name: 'Thoát xem thử' }).click();

    // 7. Laptop 1280x720 viewport check -> zero horizontal overflow
    await page.setViewportSize({ width: 1280, height: 720 });
    await expect(page.getByRole('heading', { name: 'Kiểm duyệt giao diện tối giản' })).toBeVisible();
    const overflow1280 = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth);
    expect(overflow1280).toBe(false);

    expect(consoleErrors).toEqual([]);
  });
});
