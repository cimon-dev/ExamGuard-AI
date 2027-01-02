import { useState } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import { useForm } from 'react-hook-form';
import { Link } from 'react-router-dom';
import { z } from 'zod';
import { Button, FormField, InlineAlert, Input } from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { authApi } from './auth.api';

const forgotSchema = z.object({
  email: z.string().trim().email('Email không đúng định dạng.'),
});

export function ForgotPasswordPage() {
  const [sent, setSent] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<{ email: string }>({ resolver: zodResolver(forgotSchema) });

  const onSubmit = async (values: { email: string }) => {
    setErrorMessage(null);
    setSubmitting(true);
    try {
      await authApi.forgotPassword(values.email);
      setSent(true);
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
          <h1 className="text-[16px] leading-6 font-semibold text-ink">Khôi phục mật khẩu</h1>
        </div>

        {sent ? (
          <InlineAlert
            tone="success"
            message="Nếu email tồn tại trong hệ thống, hướng dẫn đặt lại mật khẩu đã được gửi."
          />
        ) : (
          <form noValidate onSubmit={handleSubmit((v) => void onSubmit(v))} className="flex flex-col gap-4">
            {errorMessage && <InlineAlert tone="danger" message={errorMessage} />}
            <FormField label="Email tài khoản" htmlFor="forgot-email" required error={errors.email?.message}>
              <Input id="forgot-email" type="email" hasError={Boolean(errors.email)} {...register('email')} />
            </FormField>
            <Button type="submit" variant="primary" loading={submitting} className="w-full">
              Gửi yêu cầu
            </Button>
          </form>
        )}

        <Link to="/login" className="text-[13px] text-primary hover:underline">
          Quay lại đăng nhập
        </Link>
      </div>
    </div>
  );
}

