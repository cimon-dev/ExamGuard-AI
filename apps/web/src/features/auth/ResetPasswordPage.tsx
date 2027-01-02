import { useState } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import { useForm } from 'react-hook-form';
import { Link, useSearchParams } from 'react-router-dom';
import { z } from 'zod';
import { Button, FormField, InlineAlert, Input } from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { authApi } from './auth.api';

const resetSchema = z
  .object({
    token: z.string().trim().min(1, 'Thiếu mã xác nhận.'),
    newPassword: z.string().min(8, 'Mật khẩu mới cần tối thiểu 8 ký tự.'),
    confirmPassword: z.string().min(8, 'Vui lòng xác nhận mật khẩu mới.'),
  })
  .refine((d) => d.newPassword === d.confirmPassword, {
    message: 'Mật khẩu xác nhận không khớp.',
    path: ['confirmPassword'],
  });

type ResetValues = z.infer<typeof resetSchema>;

export function ResetPasswordPage() {
  const [params] = useSearchParams();
  const [done, setDone] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<ResetValues>({
    resolver: zodResolver(resetSchema),
    defaultValues: { token: params.get('token') ?? '' },
  });

  const onSubmit = async (values: ResetValues) => {
    setErrorMessage(null);
    setSubmitting(true);
    try {
      await authApi.resetPassword({ token: values.token, newPassword: values.newPassword });
      setDone(true);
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
          <h1 className="text-[16px] leading-6 font-semibold text-ink">Đặt lại mật khẩu</h1>
        </div>

        {done ? (
          <InlineAlert tone="success" message="Đặt lại mật khẩu thành công. Bạn có thể đăng nhập lại ngay." />
        ) : (
          <form noValidate onSubmit={handleSubmit((v) => void onSubmit(v))} className="flex flex-col gap-4">
            {errorMessage && <InlineAlert tone="danger" message={errorMessage} />}
            <FormField label="Mã xác nhận" htmlFor="reset-token" required error={errors.token?.message}>
              <Input id="reset-token" hasError={Boolean(errors.token)} {...register('token')} />
            </FormField>
            <FormField label="Mật khẩu mới" htmlFor="reset-pass" required error={errors.newPassword?.message}>
              <Input id="reset-pass" type="password" hasError={Boolean(errors.newPassword)} {...register('newPassword')} />
            </FormField>
            <FormField
              label="Xác nhận mật khẩu mới"
              htmlFor="reset-confirm"
              required
              error={errors.confirmPassword?.message}
            >
              <Input
                id="reset-confirm"
                type="password"
                hasError={Boolean(errors.confirmPassword)}
                {...register('confirmPassword')}
              />
            </FormField>
            <Button type="submit" variant="primary" loading={submitting} className="w-full">
              Cập nhật mật khẩu
            </Button>
          </form>
        )}

        <Link to="/login" className="text-[13px] text-primary hover:underline">
          Về trang đăng nhập
        </Link>
      </div>
    </div>
  );
}

