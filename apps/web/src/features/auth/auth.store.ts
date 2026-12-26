import { create } from 'zustand';
import { authTokenStore } from '@/lib/auth-storage';
import { onSessionExpired } from '@/lib/http';
import { authApi, type AuthUser, type TokenResponse } from './auth.api';

interface AuthState {
  user: AuthUser | null;
  bootstrapped: boolean;
  bootstrap: () => Promise<void>;
  setSession: (tokenRes: TokenResponse) => void;
  logout: () => Promise<void>;
  clearLocal: () => void;
  hasPermission: (code: string) => boolean;
  hasRole: (code: string) => boolean;
}

export const useAuthStore = create<AuthState>((set, get) => ({
  user: null,
  bootstrapped: false,

  async bootstrap() {
    if (get().bootstrapped) return;
    const token = authTokenStore.getAccessToken();
    if (!token) {
      set({ user: null, bootstrapped: true });
      return;
    }
    try {
      const user = await authApi.me();
      set({ user, bootstrapped: true });
    } catch {
      authTokenStore.clear();
      set({ user: null, bootstrapped: true });
    }
  },

  setSession(tokenRes) {
    authTokenStore.setTokens(tokenRes.accessToken, tokenRes.refreshToken);
    set({ user: tokenRes.user, bootstrapped: true });
  },

  async logout() {
    try {
      await authApi.logout();
    } catch {
      // Clear local session regardless of network state
    } finally {
      authTokenStore.clear();
      set({ user: null, bootstrapped: true });
    }
  },

  clearLocal() {
    authTokenStore.clear();
    set({ user: null, bootstrapped: true });
  },

  hasPermission(code: string) {
    const user = get().user;
    return Boolean(user && user.permissions.includes(code));
  },

  hasRole(code: string) {
    const user = get().user;
    return Boolean(user && user.roles.includes(code));
  },
}));

onSessionExpired(() => {
  useAuthStore.getState().clearLocal();
});

