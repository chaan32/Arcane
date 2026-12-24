"use client";

import dynamic from "next/dynamic";
import Image from "next/image";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { LogOut } from "lucide-react";
import { Hamburger } from "../icons/Hamburger";
import { useState } from "react";
import MobileMenu from "./MobileMenu";
import { DesktopNavLinks } from "./DesktopNavLinks";
import SearchBar from "@/components/search/SearchBar";
import LoginDialog from "@/components/auth/LoginDialog";
import { useAuth } from "@/hooks/useAuth";

// 채팅과 STOMP 코드는 로그인한 사용자만 내려받는다
const ChatDock = dynamic(() => import("@/components/chat/ChatDock"), {
  ssr: false,
});

export default function Header() {
  const [isMenuOpen, setIsMenuOpen] = useState(false);
  const [isLoginOpen, setIsLoginOpen] = useState(false);
  const pathname = usePathname();
  const { user, signOut } = useAuth();
  const accountHref = user?.role === "ADMIN" ? "/admin" : "/me";

  return (
    <header className="fixed top-0 z-50 w-full border-b border-pine-line bg-pine text-white">
      <div className="mx-auto flex h-16 max-w-[92rem] items-center justify-between gap-5 px-4">
        <div className="flex shrink-0 items-center gap-8">
          <Link href="/" className="shrink-0">
            <Image
              src="/logo_mint.png"
              alt="ARCANE 홈"
              width={1000}
              height={1000}
              sizes="128px"
              className="aspect-[5/2] w-28 object-cover lg:w-32"
              priority
            />
          </Link>
          <DesktopNavLinks />
        </div>

        {pathname !== "/" && <SearchBar variant="nav" />}

        <div className="flex shrink-0 items-center gap-2">
          {user && <ChatDock user={user} />}

          {user ? (
            <>
              <Link
                href={accountHref}
                className="hidden h-10 max-w-[12rem] items-center gap-2 rounded-md border border-pine-line px-4 text-sm font-semibold text-white transition-colors hover:bg-white/10 lg:inline-flex"
              >
                <span className="h-1.5 w-1.5 shrink-0 rounded-full bg-mint" />
                <span className="truncate">{user.name}</span>
                {user.role === "ADMIN" && (
                  <span className="rounded-md bg-primary px-2 py-0.5 text-[0.65rem] font-semibold text-white">
                    ADMIN
                  </span>
                )}
              </Link>
              <button
                type="button"
                onClick={signOut}
                className="hidden h-10 items-center gap-2 rounded-md px-3 text-sm font-semibold text-white/80 transition-colors hover:bg-white/10 hover:text-white lg:inline-flex"
              >
                <LogOut className="h-4 w-4" />
                <span className="sr-only xl:not-sr-only">로그아웃</span>
              </button>
            </>
          ) : (
            <button
              type="button"
              onClick={() => setIsLoginOpen(true)}
              className="hidden h-10 items-center justify-center rounded-md bg-mint px-5 text-sm font-semibold text-pine transition-colors hover:bg-white lg:inline-flex"
            >
              로그인
            </button>
          )}

          <button
            type="button"
            onClick={() => setIsMenuOpen(true)}
            aria-label="메뉴 열기"
            className="flex h-11 w-11 cursor-pointer items-center justify-center rounded-md text-white hover:bg-white/10 lg:hidden"
          >
            <Hamburger className="h-6 w-6" />
          </button>
          <MobileMenu
            isOpen={isMenuOpen}
            onClose={() => setIsMenuOpen(false)}
          />
        </div>
      </div>
      <LoginDialog isOpen={isLoginOpen} onClose={() => setIsLoginOpen(false)} />
    </header>
  );
}
