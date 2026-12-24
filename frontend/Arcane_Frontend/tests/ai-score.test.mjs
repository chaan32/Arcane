import test from 'node:test';
import assert from 'node:assert/strict';
import {getAiScoreValue,getAiScoreRank,formatAiScoreRank} from '../app/summoner/[name]/_lib/summonerFormatters.ts';
test('missing score is distinct from a calculated zero',()=>{
  assert.equal(getAiScoreValue({puuid:'a',ourScore:null,teamLuckScore:70}),null);
  assert.equal(getAiScoreValue({puuid:'a',ourScore:0}),0);
  for(const value of [undefined,NaN,Infinity,-1,101]) assert.equal(getAiScoreValue({puuid:'a',ourScore:value}),null);
});
test('incomplete matches do not show misleading rank one',()=>{
  const players=[{puuid:'a',ourScore:61},{puuid:'b',ourScore:null}];
  assert.equal(getAiScoreRank(players,'a'),null);
  assert.equal(getAiScoreRank(players,'b'),null);
  assert.equal(formatAiScoreRank(null),'-');
});
test('complete matches rank scores, ties and real zeros',()=>{
  const players=[{puuid:'a',ourScore:61},{puuid:'b',ourScore:61},{puuid:'c',ourScore:0}];
  assert.equal(getAiScoreRank(players,'a'),1);
  assert.equal(getAiScoreRank(players,'c'),3);
});

import {buildMatchSummary} from '../app/summoner/[name]/_lib/matchSummary.ts';

test('score averages exclude pending values but include a calculated zero', () => {
  const match = (score) => ({
    myData: {
      championId: 19, championNameEn: 'Warwick', championNameKo: '워윅',
      ourScore: score, win: true, kills: 6, deaths: 5, assists: 10, teamPosition: 'TOP',
    },
  });

  assert.equal(buildMatchSummary([match(null), match(60), match(0), match(101)]).averageAiScore, 30);
  assert.equal(buildMatchSummary([match(null)]).averageAiScore, null);
});
