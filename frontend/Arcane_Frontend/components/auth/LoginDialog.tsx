"use client";

import { X } from "lucide-react";
import { useEffect, useRef } from "react";
import { useAuth } from "@/hooks/useAuth";
import type { AuthProvider } from "@/types/community";

interface LoginDialogProps {
  isOpen: boolean;
  onClose: () => void;
}

const LOGIN_OPTIONS: Array<{
  provider: AuthProvider;
  label: string;
  description: string;
  mark: string;
  className: string;
}> = [
  {
    provider: "google",
    label: "Google로 로그인",
    description: "Google 계정으로 빠르게 시작",
    mark: "G",
    className: "bg-white text-ink ring-line hover:bg-subtle",
  },
  {
    provider: "naver",
    label: "Naver로 로그인",
    description: "Naver 계정으로 빠르게 시작",
    mark: "N",
    className: "bg-[#03c75a] text-white ring-[#03c75a] hover:bg-[#02b451]",
  },
];

export default function LoginDialog({ isOpen, onClose }: LoginDialogProps) {
  const { signIn } = useAuth();

  const dialogRef = useRef<HTMLDialogElement>(null);

  // showModal이 Escape, 포커스 가두기, 닫은 뒤 포커스 복귀를 처리한다
  useEffect(() => {
    if (!isOpen) return;

    const dialog = dialogRef.current;
    dialog?.showModal();
    document.body.style.overflow = "hidden";

    return () => {
      dialog?.close();
      document.body.style.overflow = "";
    };
  }, [isOpen]);

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby="login-dialog-title"
      onClose={onClose}
      onClick={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
      className="m-auto w-[calc(100%-2rem)] max-w-[28rem] overflow-hidden rounded-xl bg-white text-ink shadow-pop backdrop:bg-ink/35"
    >
      <div className="p-5">
        <div className="flex items-start justify-between gap-4">
          <div>
            <h2 id="login-dialog-title" className="text-2xl font-bold">
              로그인 방법 선택
            </h2>
            <p className="mt-2 break-keep text-sm font-medium leading-6 text-muted">
              사용할 계정을 선택하면 로그인 페이지로 이동합니다.
            </p>
          </div>
          <button
            type="button"
            aria-label="로그인 창 닫기"
            onClick={onClose}
            className="flex h-10 w-10 shrink-0 items-center justify-center rounded-md bg-tint text-muted ring-1 ring-line transition-colors hover:bg-tint-strong hover:text-primary"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="mt-6 flex flex-col gap-3">
          {LOGIN_OPTIONS.map((option) => (
            <button
              key={option.provider}
              type="button"
              onClick={() => signIn(option.provider)}
              className={`flex w-full items-center gap-4 rounded-lg px-4 py-4 text-left ring-1 transition-all ${option.className}`}
            >
              <span className="flex h-11 w-11 shrink-0 items-center justify-center rounded-full bg-white text-lg font-bold text-primary">
                {option.mark}
              </span>
              <span className="min-w-0 flex-1">
                <span className="block text-base font-bold">
                  {option.label}
                </span>
                <span className="mt-1 block text-xs font-medium opacity-75">
                  {option.description}
                </span>
              </span>
            </button>
          ))}
        </div>
      </div>
    </dialog>
  );
}
