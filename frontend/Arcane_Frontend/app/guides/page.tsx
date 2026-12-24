"use client";

import Link from "next/link";
import { Loader2, PenLine, Search } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { ExternalImage } from "@/components/common/ExternalImage";
import { useAuth } from "@/hooks/useAuth";
import type { GuidePost } from "@/types/community";
import LoginDialog from "@/components/auth/LoginDialog";
import { fetchGuidePostPage, searchGuidePosts } from "@/services/communityApi";
import { getDataDragonChampionIconUrl } from "@/services/dataDragonApi";

const formatGuideDate = (value: string) =>
  new Intl.DateTimeFormat("ko-KR", {
    year: "numeric",
    month: "long",
    day: "numeric",
  }).format(new Date(value));

export default function GuidesPage() {
  const { user } = useAuth();
  const [guides, setGuides] = useState<GuidePost[]>([]);
  const [isLoginOpen, setIsLoginOpen] = useState(false);
  const [isLoading, setIsLoading] = useState(true);
  const [isSearching, setIsSearching] = useState(false);
  const [errorMessage, setErrorMessage] = useState("");
  const [query, setQuery] = useState("");
  const [searchResults, setSearchResults] = useState<GuidePost[] | null>(null);
  const [nextPage, setNextPage] = useState(1);
  const [total, setTotal] = useState(0);
  const [hasMore, setHasMore] = useState(false);
  const [isLoadingMore, setIsLoadingMore] = useState(false);

  useEffect(() => {
    let isMounted = true;

    const loadGuides = async () => {
      try {
        const firstPage = await fetchGuidePostPage(0);
        if (!isMounted) return;
        setGuides(firstPage.guides);
        setTotal(firstPage.total);
        setHasMore(firstPage.hasMore);
        setNextPage(1);
        setErrorMessage("");
      } catch (error) {
        if (!isMounted) return;
        setErrorMessage(error instanceof Error ? error.message : "공략 목록을 불러오지 못했습니다.");
      } finally {
        if (isMounted) {
          setIsLoading(false);
        }
      }
    };

    void loadGuides();

    return () => {
      isMounted = false;
    };
  }, []);

  useEffect(() => {
    const normalizedQuery = query.trim();

    if (!normalizedQuery) {
      setSearchResults(null);
      setIsSearching(false);
      return;
    }

    let isMounted = true;
    const timeoutId = window.setTimeout(async () => {
      setIsSearching(true);

      try {
        const elasticsearchResults = await searchGuidePosts(
          normalizedQuery,
          "elasticsearch",
          50
        );
        if (!isMounted) return;
        setSearchResults(elasticsearchResults);
      } catch {
        try {
          const databaseResults = await searchGuidePosts(
            normalizedQuery,
            "database",
            50
          );
          if (!isMounted) return;
          setSearchResults(databaseResults);
        } catch {
          if (!isMounted) return;
          setSearchResults(null);
        }
      } finally {
        if (isMounted) {
          setIsSearching(false);
        }
      }
    }, 260);

    return () => {
      isMounted = false;
      window.clearTimeout(timeoutId);
    };
  }, [query]);

  const loadMore = async () => {
    setIsLoadingMore(true);
    try {
      const page = await fetchGuidePostPage(nextPage);
      setGuides((current) => {
        const known = new Set(current.map((guide) => guide.id));
        return [...current, ...page.guides.filter((guide) => !known.has(guide.id))];
      });
      setTotal(page.total);
      setHasMore(page.hasMore);
      setNextPage(nextPage + 1);
    } catch (error) {
      setErrorMessage(error instanceof Error ? error.message : "공략 목록을 불러오지 못했습니다.");
    } finally {
      setIsLoadingMore(false);
    }
  };

  const locallyFilteredGuides = useMemo(() => {
    const normalizedQuery = query.trim().toLowerCase();

    if (!normalizedQuery) return guides;

    return guides.filter(
      (guide) =>
        guide.title.toLowerCase().includes(normalizedQuery) ||
        guide.summary.toLowerCase().includes(normalizedQuery) ||
        guide.markdown.toLowerCase().includes(normalizedQuery) ||
        guide.champion.nameKo.toLowerCase().includes(normalizedQuery) ||
        guide.champion.nameEn.toLowerCase().includes(normalizedQuery)
    );
  }, [guides, query]);

  const visibleGuides = searchResults ?? locallyFilteredGuides;

  return (
    <div className="min-h-screen bg-canvas px-4 py-8 text-ink">
      <div className="mx-auto flex w-full max-w-[90rem] flex-col gap-5">
        <section>
          <div className="flex flex-col gap-5 lg:flex-row lg:items-end lg:justify-between">
            <div>
              <h1 className="text-3xl font-bold tracking-tight lg:text-4xl">
                공략 게시판
              </h1>
              <p className="mt-2 max-w-2xl break-keep text-sm leading-6 text-muted lg:text-base">
                챔피언별 공략을 정리하고 댓글과 채팅으로 바로 이어서 대화합니다.
              </p>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              {user ? (
                <Link
                  href="/guides/new"
                  className="inline-flex h-12 items-center gap-2 rounded-md bg-primary px-5 text-sm font-semibold text-white transition-all hover:bg-primary"
                >
                  <PenLine className="h-4 w-4" />
                  공략 작성
                </Link>
              ) : (
                <button
                  type="button"
                  onClick={() => setIsLoginOpen(true)}
                  className="h-12 rounded-md bg-primary px-5 text-sm font-semibold text-white"
                >
                  로그인하고 작성
                </button>
              )}
            </div>
          </div>
        </section>

        <section className="grid items-start gap-4 lg:grid-cols-[20rem_minmax(0,1fr)]">
          <aside className="rounded-xl border border-line bg-white p-4">
            <div className="flex h-12 items-center gap-2 rounded-lg border border-line bg-subtle px-4">
              <Search className="h-4 w-4 text-primary" />
              <input
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                placeholder="공략 또는 챔피언 검색"
                aria-label="공략 또는 챔피언 검색"
                className="min-w-0 flex-1 bg-transparent text-sm font-medium text-ink outline-none placeholder:text-faint"
              />
            </div>
            <div className="mt-4 rounded-lg bg-subtle p-4">
              <div className="text-sm font-semibold text-ink">게시판 현황</div>
              <div className="mt-3 text-center">
                <div className="rounded-lg bg-white px-3 py-4 ring-1 ring-line">
                  <div className="text-2xl font-bold text-primary">
                    {total}
                  </div>
                  <div className="text-xs font-medium text-muted">공략</div>
                </div>
              </div>
            </div>
          </aside>

          <div className="grid gap-4 xl:grid-cols-2">
            {isLoading && (
              <div className="rounded-xl border border-line bg-white p-10 text-center text-sm font-medium text-muted">
                <Loader2 className="mx-auto h-8 w-8 animate-spin text-primary" />
                <p className="mt-3">공략 목록을 불러오는 중입니다.</p>
              </div>
            )}

            {!isLoading && errorMessage && (
              <div className="rounded-xl border border-line bg-white p-10 text-center text-sm font-medium text-muted">
                {errorMessage}
              </div>
            )}

            {!isLoading && !errorMessage && isSearching && (
              <div className="rounded-xl border border-line bg-white p-10 text-center text-sm font-medium text-muted">
                <Loader2 className="mx-auto h-8 w-8 animate-spin text-primary" />
                <p className="mt-3">공략 내용을 검색하는 중입니다.</p>
              </div>
            )}

            {!isLoading && !errorMessage && !isSearching && visibleGuides.map((guide) => (
              <Link
                key={guide.id}
                href={`/guides/${guide.id}`}
                className="group overflow-hidden rounded-xl border border-line bg-white transition-all"
              >
                <div className="flex gap-4 p-4">
                  <div className="relative h-24 w-24 shrink-0 overflow-hidden rounded-xl bg-tint">
                    <ExternalImage
                      src={
                        guide.coverImageUrl ||
                        getDataDragonChampionIconUrl(guide.champion.imageFull)
                      }
                      alt={guide.champion.nameKo}
                      width={96}
                      height={96}
                      sizes="96px"
                      fallback={<div className="h-full w-full bg-tint" />}
                      className="h-full w-full object-cover transition-transform group-hover:scale-105"
                    />
                  </div>
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center gap-2">
                      <span className="rounded-md bg-tint px-2.5 py-1 text-xs font-semibold text-primary">
                        {guide.champion.nameKo}
                      </span>
                      <span className="text-xs font-medium text-muted">
                        {formatGuideDate(guide.updatedAt)}
                      </span>
                    </div>
                    <h2 className="mt-3 line-clamp-2 text-xl font-bold leading-tight text-ink">
                      {guide.title}
                    </h2>
                    <p className="mt-2 line-clamp-2 text-sm font-medium leading-6 text-muted">
                      {guide.summary}
                    </p>
                    <div className="mt-4 flex items-center justify-between text-xs font-medium text-muted">
                      <span>{guide.author.name}</span>
                    </div>
                  </div>
                </div>
              </Link>
            ))}

            {!isLoading && !errorMessage && !isSearching && searchResults === null && !query.trim() && hasMore && (
              <div className="xl:col-span-2">
                <button
                  type="button"
                  onClick={() => void loadMore()}
                  disabled={isLoadingMore}
                  className="flex h-12 w-full items-center justify-center gap-2 rounded-xl border border-line bg-white text-sm font-semibold text-ink transition-all hover:bg-subtle disabled:opacity-60"
                >
                  {isLoadingMore && <Loader2 className="h-4 w-4 animate-spin text-primary" />}
                  {isLoadingMore ? "불러오는 중" : "공략 더 보기"}
                </button>
              </div>
            )}

            {!isLoading && !errorMessage && !isSearching && visibleGuides.length === 0 && (
              <div className="rounded-xl border border-line bg-white p-10 text-center text-sm font-medium text-muted">
                검색 결과가 없습니다.
              </div>
            )}
          </div>
        </section>
      </div>
      <LoginDialog isOpen={isLoginOpen} onClose={() => setIsLoginOpen(false)} />
    </div>
  );
}
