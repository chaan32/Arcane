"use client";

import { ImagePlus, Loader2, Send } from "lucide-react";
import Image from "next/image";
import { useRouter } from "next/navigation";
import { ChangeEvent, useMemo, useState } from "react";
import ChampionGuidePicker from "@/components/guides/ChampionGuidePicker";
import ItemGuidePicker, {
  getGuideItemMarkdown,
  type GuideItem,
} from "@/components/guides/ItemGuidePicker";
import MarkdownPreview from "@/components/guides/MarkdownPreview";
import { useAuth } from "@/hooks/useAuth";
import type { GuideChampion } from "@/types/community";
import LoginDialog from "@/components/auth/LoginDialog";
import { createGuidePost, uploadGuideImage } from "@/services/communityApi";

const MAX_GUIDE_IMAGE_SIZE_BYTES = 5 * 1024 * 1024;
const ALLOWED_GUIDE_IMAGE_TYPES = new Set([
  "image/jpeg",
  "image/png",
  "image/webp",
  "image/gif",
]);

export default function NewGuidePage() {
  const router = useRouter();
  const { user } = useAuth();
  const [isLoginOpen, setIsLoginOpen] = useState(false);
  const [title, setTitle] = useState("");
  const [summary, setSummary] = useState("");
  const [selectedChampion, setSelectedChampion] =
    useState<GuideChampion | null>(null);
  const [markdown, setMarkdown] = useState(
    "## 핵심 운영\n\n- 라인전에서 가장 중요한 포인트\n- 첫 귀환 이후 아이템 선택\n\n## 콤보\n\n`Q` 이후 평타를 섞어주세요.\n\n## 주의할 점\n\n상대 정글 위치를 확인하기 전에는 무리하지 않습니다."
  );
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [isUploadingImages, setIsUploadingImages] = useState(false);
  const [message, setMessage] = useState("");

  const canSubmit = useMemo(
    () =>
      Boolean(
        user &&
          selectedChampion &&
          title.trim().length >= 2 &&
          markdown.trim().length >= 10 &&
          !isSubmitting &&
          !isUploadingImages
      ),
    [isSubmitting, isUploadingImages, markdown, selectedChampion, title, user]
  );

  const handleImageUpload = async (event: ChangeEvent<HTMLInputElement>) => {
    const input = event.currentTarget;
    const files = Array.from(event.target.files ?? []);
    if (files.length === 0) return;

    const invalidFile = files.find(
      (file) =>
        !ALLOWED_GUIDE_IMAGE_TYPES.has(file.type) ||
        file.size > MAX_GUIDE_IMAGE_SIZE_BYTES
    );

    if (invalidFile) {
      setMessage("이미지는 png, jpg, webp, gif 형식으로 5MB 이하만 업로드할 수 있습니다.");
      input.value = "";
      return;
    }

    setIsUploadingImages(true);
    setMessage("이미지를 업로드하는 중입니다.");

    try {
      const uploadedImages = await Promise.all(files.map(uploadGuideImage));
      setMarkdown((currentMarkdown) =>
        [
          currentMarkdown,
          "",
          ...uploadedImages.map(
            (image, index) => `![공략 이미지 ${index + 1}](${image.url})`
          ),
        ].join("\n")
      );
      setMessage(`${uploadedImages.length}개 이미지가 추가되었습니다.`);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "이미지 업로드에 실패했습니다.");
    } finally {
      setIsUploadingImages(false);
      input.value = "";
    }
  };

  const handleItemInsert = (item: GuideItem) => {
    setMarkdown((currentMarkdown) =>
      [currentMarkdown, "", getGuideItemMarkdown(item)].join("\n")
    );
  };

  const handleSubmit = async () => {
    if (!canSubmit || !user || !selectedChampion) return;

    setIsSubmitting(true);
    setMessage("공략을 등록하는 중입니다.");

    try {
      const guide = await createGuidePost({
        title: title.trim(),
        championId: selectedChampion.id,
        markdown:
          summary.trim().length > 0
            ? [`> ${summary.trim()}`, "", markdown].join("\n")
            : markdown,
      });

      router.push(`/guides/${guide.id}`);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "공략 등록에 실패했습니다.");
    } finally {
      setIsSubmitting(false);
    }
  };

  if (!user) {
    return (
      <div className="min-h-screen bg-canvas px-4 py-12 text-ink">
        <div className="mx-auto max-w-[34rem] rounded-xl border border-line bg-white p-8 text-center">
          <Image
            src="/sad_mumu.png"
            alt="로그인 안내"
            width={144}
            height={144}
            className="mx-auto h-36 w-36 object-contain"
          />
          <h1 className="mt-4 text-2xl font-bold">로그인이 필요합니다</h1>
          <div className="mt-6 flex justify-center gap-2">
            <button
              type="button"
              onClick={() => setIsLoginOpen(true)}
              className="rounded-md bg-primary px-5 py-3 text-sm font-semibold text-white"
            >
              로그인 방법 선택
            </button>
          </div>
        </div>
        <LoginDialog isOpen={isLoginOpen} onClose={() => setIsLoginOpen(false)} />
      </div>
    );
  }

  return (
    <div className="min-h-screen bg-canvas px-4 py-8 text-ink">
      <div className="mx-auto grid w-full max-w-[90rem] gap-5 xl:grid-cols-[minmax(0,0.95fr)_minmax(0,1.05fr)]">
        <section className="rounded-xl border border-line bg-white p-5">
          <div className="mb-5">
            <h1 className="text-3xl font-bold">공략 작성</h1>
          </div>

          <div className="flex flex-col gap-4">
            <ChampionGuidePicker
              selectedChampion={selectedChampion}
              onSelect={setSelectedChampion}
            />
            <input
              value={title}
              onChange={(event) => setTitle(event.target.value)}
              placeholder="제목"
              className="h-14 rounded-lg border border-line bg-subtle px-4 text-lg font-bold text-ink outline-none placeholder:text-faint"
            />
            <input
              value={summary}
              onChange={(event) => setSummary(event.target.value)}
              placeholder="요약"
              className="h-12 rounded-lg border border-line bg-subtle px-4 text-sm font-medium text-ink outline-none placeholder:text-faint"
            />
            <textarea
              value={markdown}
              onChange={(event) => setMarkdown(event.target.value)}
              className="min-h-[30rem] resize-y rounded-xl border border-line bg-subtle p-4 font-mono text-sm leading-7 text-ink outline-none placeholder:text-faint"
            />
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="flex flex-wrap items-center gap-2">
                <label className="inline-flex h-12 cursor-pointer items-center gap-2 rounded-md border border-line bg-tint px-5 text-sm font-semibold text-primary transition-colors hover:bg-tint-strong">
                  <ImagePlus className="h-4 w-4" />
                  {isUploadingImages ? "업로드 중" : "이미지 추가"}
                  <input
                    type="file"
                    accept="image/*"
                    multiple
                    onChange={handleImageUpload}
                    disabled={isUploadingImages}
                    className="hidden"
                  />
                </label>
                <ItemGuidePicker onSelect={handleItemInsert} />
              </div>
              <button
                type="button"
                onClick={handleSubmit}
                disabled={!canSubmit}
                className="inline-flex h-12 items-center gap-2 rounded-md bg-primary px-6 text-sm font-semibold text-white transition-all hover:bg-primary disabled:cursor-not-allowed disabled:bg-primary-line"
              >
                {isSubmitting ? <Loader2 className="h-4 w-4 animate-spin" /> : <Send className="h-4 w-4" />}
                {isSubmitting ? "등록 중" : "등록"}
              </button>
            </div>
            {message && (
              <p className="text-sm font-medium text-muted">{message}</p>
            )}
          </div>
        </section>

        <section className="rounded-xl border border-line bg-white p-5">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="text-xl font-bold">미리보기</h2>
            {selectedChampion && (
              <span className="rounded-md bg-tint px-3 py-1 text-xs font-semibold text-primary">
                {selectedChampion.nameKo}
              </span>
            )}
          </div>
          <MarkdownPreview markdown={markdown} />
        </section>
      </div>
    </div>
  );
}
