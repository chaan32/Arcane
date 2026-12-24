"use client";

import { useCallback, useEffect, useState } from "react";
import {
  AUTH_CHANGE_EVENT,
  AUTH_STORAGE_KEY,
  getCurrentUser,
  startOAuthLogin,
  clearSession,
} from "@/lib/auth";
import type { AuthProvider, AuthUser } from "@/types/community";

export const useAuth = () => {
  const [user, setUser] = useState<AuthUser | null>(null);

  const refreshUser = useCallback(() => {
    setUser(getCurrentUser());
  }, []);

  useEffect(() => {
    refreshUser();

    const handleStorage = (event: StorageEvent) => {
      if (event.key === AUTH_STORAGE_KEY) {
        refreshUser();
      }
    };

    window.addEventListener(AUTH_CHANGE_EVENT, refreshUser);
    window.addEventListener("storage", handleStorage);

    return () => {
      window.removeEventListener(AUTH_CHANGE_EVENT, refreshUser);
      window.removeEventListener("storage", handleStorage);
    };
  }, [refreshUser]);

  const signIn = useCallback((provider: AuthProvider = "google") => {
    void startOAuthLogin(provider)?.catch(() => {
      window.alert("소셜 로그인을 시작하지 못했습니다. 잠시 후 다시 시도해주세요.");
    });
  }, []);

  const signOut = useCallback(() => {
    clearSession();
    setUser(null);
  }, []);

  return {
    user,
    isAuthenticated: Boolean(user),
    signIn,
    signOut,
  };
};
