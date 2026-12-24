import { SkillTooltip } from "@/components/common/SkillTooltip";
import {
  getDataDragonChampionIconUrl,
  getDataDragonPassiveIconUrl,
  getDataDragonSpellIconUrl,
} from "@/services/dataDragonApi";
import type { ChampionInfo } from "@/types/champion";
import Image from "next/image";

interface ChampionProfileProps {
  championNameEn: string;
  championName: string;
  championDisplayName: string;
  skill?: ChampionInfo;
}

// 역할군 영문을 한글로 변환 _ api에서 영어로 내려주고 있음
const translateTag = (tag: string): string => {
  const tagMap: Record<string, string> = {
    Mage: "마법사",
    Fighter: "전사",
    Tank: "탱커",
    Assassin: "암살자",
    Marksman: "원거리",
    Support: "서포터",
  };
  return tagMap[tag] || tag;
};

export function ChampionProfile({
  championNameEn,
  championName,
  championDisplayName,
  skill,
}: ChampionProfileProps) {
  return (
    <div className="flex min-w-0 flex-row items-center gap-[1.5rem]">
      <div className="relative h-24 w-24 shrink-0 overflow-hidden rounded-lg border border-pine-line bg-pine lg:h-32 lg:w-32">
        <Image
          src={getDataDragonChampionIconUrl(
            skill?.imageFull || `${championNameEn}.png`,
            skill?.version
          )}
          alt={championDisplayName}
          width={128}
          height={128}
          sizes="128px"
          className="w-full h-full object-cover"
        />
      </div>

      <div className="flex min-w-0 flex-col">
        <div className="mb-[1rem] flex flex-col gap-[0.45rem]">
          {skill?.tags && skill.tags.length > 0 && (
            <div className="flex flex-row items-center gap-3">
              {skill.tags.map((tag) => (
                <span
                  key={tag}
                  className="text-sm font-medium text-mint"
                >
                  {translateTag(tag)}
                </span>
              ))}
            </div>
          )}
          <div className="flex min-w-0 flex-row items-center gap-[0.5rem]">
            <h1 className="truncate text-3xl font-bold leading-tight text-white lg:text-5xl">
              {championName}
            </h1>
          </div>
        </div>

        <div className="flex gap-[0.4rem]">
          {skill?.passive && (
            <SkillTooltip
              title={`패시브: ${skill.passive.name}`}
              description={skill.passive.description}
            >
              <Image
                src={getDataDragonPassiveIconUrl(skill.passive.imageFull, skill.version)}
                className="h-10 w-10 lg:h-12 lg:w-12 rounded-md border border-pine-line cursor-help"
                alt="P"
                width={48}
                height={48}
                sizes="48px"
              />
            </SkillTooltip>
          )}
          {skill?.spells?.slice(0, 4).map((spell, index) => (
            <SkillTooltip
              key={index}
              title={`${spell.spellKey}: ${spell.name}`}
              description={spell.description}
              additionalInfo={`쿨다운: ${spell.cooldown} | 코스트: ${spell.cost}`}
            >
              <Image
                src={getDataDragonSpellIconUrl(spell.imageFull, spell.version || skill.version)}
                className="h-10 w-10 lg:h-12 lg:w-12 rounded-md border border-pine-line cursor-help"
                alt={spell.spellKey}
                width={48}
                height={48}
                sizes="48px"
              />
            </SkillTooltip>
          ))}
        </div>
      </div>
    </div>
  );
}
