import { useEffect, useState } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { BrowserRouter, Link, Route, Routes } from 'react-router-dom';
import { StatusTag, ToastProvider } from '@/components/ui';
import { UiPreviewPage } from '@/features/dev-preview/UiPreviewPage';

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
});

interface SystemStatus {
  api: 'loading' | 'up' | 'down';
  ai: 'loading' | 'up' | 'loading_model' | 'down';
}

function SystemHomePage() {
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

  const renderStatus = (val: SystemStatus['api'] | SystemStatus['ai']) => {
    if (val === 'up') return <StatusTag label="Sẵn sàng" tone="success" />;
    if (val === 'loading' || val === 'loading_model') return <StatusTag label="Đang khởi động" tone="info" />;
    return <StatusTag label="Tạm gián đoạn" tone="warning" />;
  };

  return (
    <div className="min-h-screen bg-page text-ink">
      <header className="h-[52px] border-b border-line px-6 flex items-center justify-between">
        <span className="font-semibold text-[15px] tracking-tight">ExamGuard AI</span>
        <div className="flex items-center gap-4 text-[13px]">
          {import.meta.env.DEV && (
            <Link to="/dev/ui-preview" className="text-primary hover:underline font-medium">
              Kiểm duyệt giao diện
            </Link>
          )}
          <span className="text-muted">Hệ thống thi trực tuyến</span>
        </div>
      </header>

      <main className="max-w-2xl mx-auto px-6 py-8">
        <h1 className="text-[20px] font-semibold mb-4">Trạng thái hệ thống</h1>
        <table className="w-full border border-line text-[14px] border-collapse">
          <thead>
            <tr className="bg-subtle border-b border-line text-left">
              <th className="py-2.5 px-3 font-medium">Dịch vụ</th>
              <th className="py-2.5 px-3 font-medium w-48">Trạng thái</th>
            </tr>
          </thead>
          <tbody>
            <tr className="border-b border-line">
              <td className="py-2.5 px-3">Hệ thống nghiệp vụ</td>
              <td className="py-2.5 px-3">{renderStatus(status.api)}</td>
            </tr>
            <tr>
              <td className="py-2.5 px-3">Dịch vụ xác thực khuôn mặt</td>
              <td className="py-2.5 px-3">{renderStatus(status.ai)}</td>
            </tr>
          </tbody>
        </table>
      </main>
    </div>
  );
}

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <BrowserRouter>
          <Routes>
            <Route path="/" element={<SystemHomePage />} />
            {import.meta.env.DEV && <Route path="/dev/ui-preview" element={<UiPreviewPage />} />}
            <Route path="*" element={<SystemHomePage />} />
          </Routes>
        </BrowserRouter>
      </ToastProvider>
    </QueryClientProvider>
  );
}

export default App;
