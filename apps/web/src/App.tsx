import { useEffect, useState } from 'react';

interface SystemStatus {
  api: 'loading' | 'up' | 'down';
  ai: 'loading' | 'up' | 'loading_model' | 'down';
}

export function App() {
  const [status, setStatus] = useState<SystemStatus>({ api: 'loading', ai: 'loading' });

  useEffect(() => {
    let active = true;
    async function check() {
      try {
        const res = await fetch('/api/v1/health');
        if (!active) return;
        setStatus((prev) => ({ ...prev, api: res.ok ? 'up' : 'down' }));
      } catch {
        if (!active) return;
        setStatus((prev) => ({ ...prev, api: 'down' }));
      }

      try {
        const res = await fetch('/api/v1/health/ai');
        if (!active) return;
        if (!res.ok) {
          setStatus((prev) => ({ ...prev, ai: 'down' }));
          return;
        }
        const data = (await res.json()) as { ready?: boolean; status?: string };
        setStatus((prev) => ({
          ...prev,
          ai: data.ready ? 'up' : data.status === 'LOADING' ? 'loading_model' : 'down',
        }));
      } catch {
        if (!active) return;
        setStatus((prev) => ({ ...prev, ai: 'down' }));
      }
    }
    void check();
    return () => {
      active = false;
    };
  }, []);

  const renderLabel = (val: SystemStatus['api'] | SystemStatus['ai']) => {
    if (val === 'up') return 'Sẵn sàng';
    if (val === 'loading' || val === 'loading_model') return 'Đang khởi động';
    return 'Tạm gián đoạn';
  };

  return (
    <div className="min-h-screen bg-page text-ink">
      <header className="h-[52px] border-b border-line px-6 flex items-center justify-between">
        <span className="font-semibold text-[15px] tracking-tight">ExamGuard AI</span>
        <span className="text-[13px] text-muted">Hệ thống thi trực tuyến</span>
      </header>

      <main className="max-w-2xl mx-auto px-6 py-8">
        <h1 className="text-[20px] font-semibold mb-4">Trạng thái khởi tạo</h1>
        <table className="w-full border border-line text-[14px] border-collapse">
          <thead>
            <tr className="bg-subtle border-b border-line text-left">
              <th className="py-2.5 px-3 font-medium">Dịch vụ</th>
              <th className="py-2.5 px-3 font-medium w-44">Trạng thái</th>
            </tr>
          </thead>
          <tbody>
            <tr className="border-b border-line">
              <td className="py-2.5 px-3">Hệ thống nghiệp vụ</td>
              <td className="py-2.5 px-3">{renderLabel(status.api)}</td>
            </tr>
            <tr>
              <td className="py-2.5 px-3">Dịch vụ xác thực khuôn mặt</td>
              <td className="py-2.5 px-3">{renderLabel(status.ai)}</td>
            </tr>
          </tbody>
        </table>
      </main>
    </div>
  );
}

export default App;

