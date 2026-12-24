import Image from "next/image";
import SearchBar from "@/components/search/SearchBar";

// 홈 배경 후보. 아래 heroImage만 바꾸면 교체된다
const HERO_IMAGES = {
  mascot: {
    src: "/hero-mascot.svg",
    position: "object-[97%_50%]",
    scrim: "to-transparent to-35% lg:to-45%",
  },
  teemo: {
    src: "https://ddragon.leagueoflegends.com/cdn/img/champion/splash/Teemo_0.jpg",
    position: "object-[60%_20%]",
    scrim: "via-pine/70 to-pine/10 lg:via-pine/75 lg:to-transparent",
  },
};
const heroImage = HERO_IMAGES.mascot;

export default function Home() {
  return (
    <section className="relative isolate flex min-h-[calc(100svh-4rem)] flex-col items-center justify-end bg-pine px-4 pb-[30vh] lg:items-start lg:justify-center lg:pb-0">
      {/* 검색 드롭다운이 잘리지 않도록 overflow는 이미지 쪽에만 건다 */}
      <div className="absolute inset-x-0 top-0 bottom-[52%] -z-10 overflow-hidden lg:bottom-0">
        <Image
          src={heroImage.src}
          alt=""
          fill
          priority
          sizes="100vw"
          className={`object-cover ${heroImage.position}`}
        />
        <div
          className={`absolute inset-0 bg-linear-to-t from-pine lg:bg-linear-to-r ${heroImage.scrim}`}
        />
      </div>

      <div className="w-full max-w-[40rem] lg:ml-[max(1.5rem,calc((100vw-88rem)/2))]">
        <h1>
          <Image
            src="/logo_mint.png"
            alt="ARCANE"
            width={1000}
            height={1000}
            sizes="(min-width: 1024px) 480px, 288px"
            priority
            className="mx-auto aspect-[5/2] w-72 object-cover lg:mx-0 lg:w-[30rem]"
          />
        </h1>
        <p className="mb-5 mt-3 text-center text-base font-medium text-mint lg:text-left lg:text-lg">
          리그 오브 레전드 전적 검색과 챔피언 분석
        </p>
        <SearchBar />
      </div>
    </section>
  );
}
