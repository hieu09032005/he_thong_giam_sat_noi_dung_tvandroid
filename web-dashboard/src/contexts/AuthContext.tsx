import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
  type ReactNode,
} from 'react';
import { setInMemoryToken, setUnauthorizedHandler } from '../services/apiClient';
import { authService } from '../services/authService';
import type { LoginRequest, ParentProfile, RegisterRequest } from '../types/api';

interface AuthContextValue {
  user: ParentProfile | null;
  accessToken: string | null;
  isAuthenticated: boolean;
  sessionNotice: string | null;
  login: (payload: LoginRequest) => Promise<void>;
  register: (payload: RegisterRequest) => Promise<ParentProfile>;
  logout: () => void;
  refreshProfile: () => Promise<void>;
  clearSessionNotice: () => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [accessToken, setAccessToken] = useState<string | null>(null);
  const [user, setUser] = useState<ParentProfile | null>(null);
  const [sessionNotice, setSessionNotice] = useState<string | null>(null);
  const expiryTimerRef = useRef<number | null>(null);

  const clearExpiryTimer = useCallback(() => {
    if (expiryTimerRef.current !== null) {
      window.clearTimeout(expiryTimerRef.current);
      expiryTimerRef.current = null;
    }
  }, []);

  const clearSession = useCallback(
    (notice: string | null = null) => {
      clearExpiryTimer();
      setInMemoryToken(null);
      setAccessToken(null);
      setUser(null);
      setSessionNotice(notice);
    },
    [clearExpiryTimer],
  );

  useEffect(() => {
    setUnauthorizedHandler(() => {
      clearSession('Phiên đăng nhập đã hết hạn hoặc không hợp lệ. Vui lòng đăng nhập lại.');
    });
    return () => {
      setUnauthorizedHandler(null);
      clearExpiryTimer();
    };
  }, [clearExpiryTimer, clearSession]);

  const login = useCallback(
    async (payload: LoginRequest) => {
      clearSession(null);
      const tokenResponse = await authService.login({
        email: payload.email.trim(),
        password: payload.password,
      });

      setInMemoryToken(tokenResponse.accessToken);
      try {
        const profile = await authService.getMe();
        setAccessToken(tokenResponse.accessToken);
        setUser(profile);
        setSessionNotice(null);

        if (tokenResponse.expiresIn > 0) {
          const timeoutMs = Math.min(tokenResponse.expiresIn * 1000, 2_147_483_647);
          expiryTimerRef.current = window.setTimeout(() => {
            clearSession('Phiên đăng nhập đã hết hạn (24 giờ). Vui lòng đăng nhập lại.');
          }, timeoutMs);
        }
      } catch (error) {
        setInMemoryToken(null);
        setAccessToken(null);
        setUser(null);
        throw error;
      }
    },
    [clearSession],
  );

  const register = useCallback(async (payload: RegisterRequest) => {
    return authService.register({
      email: payload.email.trim(),
      password: payload.password,
      displayName: payload.displayName.trim(),
    });
  }, []);

  const logout = useCallback(() => {
    clearSession(null);
  }, [clearSession]);

  const refreshProfile = useCallback(async () => {
    if (!accessToken) {
      return;
    }
    const profile = await authService.getMe();
    setUser(profile);
  }, [accessToken]);

  const clearSessionNotice = useCallback(() => {
    setSessionNotice(null);
  }, []);

  return (
    <AuthContext.Provider
      value={{
        user,
        accessToken,
        isAuthenticated: Boolean(accessToken && user),
        sessionNotice,
        login,
        register,
        logout,
        refreshProfile,
        clearSessionNotice,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

// eslint-disable-next-line react-refresh/only-export-components
export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth phải được sử dụng bên trong AuthProvider');
  }
  return context;
}
