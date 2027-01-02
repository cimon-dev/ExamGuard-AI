import axios, { AxiosError, type AxiosAdapter, type AxiosResponse } from 'axios';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { authTokenStore } from './auth-storage';
import { createHttpClient } from './http';

/** Máy chủ chỉ nhận mã truy cập mới; mã cũ bị từ chối vì còn ghi "phải đổi mật khẩu". */
const adapter: AxiosAdapter = async (config) => {
  const accepted = config.headers.Authorization === 'Bearer new';
  const response: AxiosResponse = {
    data: accepted ? 'ok' : { code: 'PASSWORD_CHANGE_REQUIRED' },
    status: accepted ? 200 : 403,
    statusText: '',
    headers: {},
    config,
  };
  if (accepted) return response;
  throw new AxiosError('refused', undefined, config, null, response);
};

describe('http client', () => {
  beforeEach(() => authTokenStore.setTokens('old', 'refresh'));

  afterEach(() => {
    vi.restoreAllMocks();
    authTokenStore.clear();
  });

  it('gets a fresh token when the old one still asks for a password change', async () => {
    const refresh = vi.spyOn(axios, 'post').mockResolvedValue({ data: { accessToken: 'new' } });
    const client = createHttpClient();
    client.defaults.adapter = adapter;

    expect((await client.get('/student/sessions')).data).toBe('ok');
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it('reports it once when the password really has to be changed', async () => {
    const refresh = vi.spyOn(axios, 'post').mockResolvedValue({ data: { accessToken: 'still-flagged' } });
    const client = createHttpClient();
    client.defaults.adapter = adapter;

    await expect(client.get('/student/sessions')).rejects.toMatchObject({ code: 'PASSWORD_CHANGE_REQUIRED' });
    expect(refresh).toHaveBeenCalledTimes(1);
  });
});
