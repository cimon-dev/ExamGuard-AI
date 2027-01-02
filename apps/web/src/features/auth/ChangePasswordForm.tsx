import { useState } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import { useForm } from 'react-hook-form';
import { z } from 'zod';
import { Button, FormField, InlineAlert, Input } from '@/components/ui';
import { extractUserError } from '@/lib/error-messages';
import { authApi } from './auth.api';

const schema = z
  .object({
    currentPassword: z.string().min(1, 'Vui lòng nhập mật khẩu hiện tại.'),
    newPassword: z.string().min(8, 'Mật khẩu mới cần tối thiểu 8 ký tự.'),
    confirmPassword: z.string().min(8, 'Vui lòng xác nhận mật khẩu mới.'),
  })
  .refine((d) => d.newPassword !== d.currentPassword, {
    message: 'Mật khẩu mới phải khác mật khẩu hiện tại.',
    path: ['newPassword'],
  })
  .refine((d) => d.newPassword === d.confirmPassword, {
    message: 'Mật khẩu xác nhận không khớp.',
    path: ['confirmPassword'],
  });

type FormValues = z.infer<typeof schema>;

interface ChangePasswordFormProps {
  onChanged: () => void | Promise<void>;
}

export function ChangePasswordForm({ onChanged }: ChangePasswordFormProps) {
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    reset,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema) });

  const onSubmit = async ({ currentPassword, newPassword }: FormValues) => {
    setErrorMessage(null);
    try {
      await authApi.changePassword({ currentPassword, newPassword });
    } catch (err) {
      const error = extractUserError(err);
      if (error.code === 'AUTH_INVALID_CREDENTIALS') {
        setError('currentPassword', { message: 'Mật khẩu hiện tại không đúng.' }, { shouldFocus: true });
      } else {
        setErrorMessage(error.message);
      }
      return;
    }
    reset();
    await onChanged();
  };

  return (
    <form noValidate onSubmit={handleSubmit(onSubmit)} className="flex flex-col gap-4">
      {errorMessage && <InlineAlert tone="danger" message={errorMessage} />}
      <FormField label="Mật khẩu hiện tại" htmlFor="cp-cur" required error={errors.currentPassword?.message}>
        <Input
          id="cp-cur"
          type="password"
          autoComplete="current-password"
          hasError={Boolean(errors.currentPassword)}
          {...register('currentPassword')}
        />
      </FormField>
      <FormField label="Mật khẩu mới" htmlFor="cp-new" required error={errors.newPassword?.message}>
        <Input
          id="cp-new"
          type="password"
          autoComplete="new-password"
          hasError={Boolean(errors.newPassword)}
          {...register('newPassword')}
        />
      </FormField>
      <FormField label="Xác nhận mật khẩu mới" htmlFor="cp-cfm" required error={errors.confirmPassword?.message}>
        <Input
          id="cp-cfm"
          type="password"
          autoComplete="new-password"
          hasError={Boolean(errors.confirmPassword)}
          {...register('confirmPassword')}
        />
      </FormField>
      <Button type="submit" variant="primary" loading={isSubmitting} className="self-start">
        Cập nhật mật khẩu
      </Button>
    </form>
  );
}
