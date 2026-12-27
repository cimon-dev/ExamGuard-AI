import { useState } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import { useForm } from 'react-hook-form';
import { Link, useNavigate } from 'react-router-dom';
import { z } from 'zod';
import { Button, FormField, InlineAlert, Input } from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { authApi } from './auth.api';
import { useAuthStore } from './auth.store';

const loginSchema = z.object({
  username: z.string().trim().min(1, 'Vui lòng nhập tài khoản hoặc email.'),
  password: z.string().min(1, 'Vui lòng nhập mật khẩu.'),
});

type LoginValues = z.infer<typeof loginSchema>;

export function LoginPage() {
  const navigate = useNavigate();
  const setSession = useAuthStore((s) => s.setSession);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<LoginValues>({
    resolver: zodResolver(loginSchema),
  });

  const onSubmit = async (values: LoginValues) => {
    setErrorMessage(null);
    setSubmitting(true);
    try {
      const res = await authApi.login({
        username: values.username,
        password: values.password,
        deviceFingerprint: navigator.userAgent.slice(0, 120),
      });
      setSession(res);
      if (res.user.permissions.includes('USER_READ')) {
        navigate('/admin/users', { replace: true });
      } else if (res.user.permissions.includes('QUESTION_READ')) {
        navigate('/teacher/questions', { replace: true });
      } else if (res.user.permissions.includes('PROCTORING_READ')) {
        navigate('/proctor/sessions', { replace: true });
      } else if (res.user.roles.includes('STUDENT')) {
        navigate('/student/sessions', { replace: true });
      } else {
        navigate('/account', { replace: true });
      }
    } catch (err) {
      setErrorMessage(extractUserError(err).message);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="min-h-screen bg-subtle flex items-center justify-center p-4">
      <div className="w-full max-w-[380px] bg-page border border-line p-6 flex flex-col gap-5">
        <div className="border-b border-line pb-3">
          <h1 className="text-[18px] font-semibold text-ink">ExamGuard AI</h1>
        </div>

        {errorMessage && <InlineAlert tone="danger" message={errorMessage} />}

        <form noValidate onSubmit={handleSubmit((v) => void onSubmit(v))} className="flex flex-col gap-4">
          <FormField label="Tài khoản hoặc email" htmlFor="login-username" required error={errors.username?.message}>
            <Input
              id="login-username"
              autoComplete="username"
              hasError={Boolean(errors.username)}
              {...register('username')}
            />
          </FormField>

          <FormField label="Mật khẩu" htmlFor="login-password" required error={errors.password?.message}>
            <Input
              id="login-password"
              type="password"
              autoComplete="current-password"
              hasError={Boolean(errors.password)}
              {...register('password')}
            />
          </FormField>

          <div className="flex items-center justify-between text-[13px]">
            <Link to="/forgot-password" className="text-primary hover:underline">
              Quên mật khẩu
            </Link>
          </div>

          <Button type="submit" variant="primary" loading={submitting} className="w-full">
            Đăng nhập
          </Button>
        </form>
      </div>
    </div>
  );
}

