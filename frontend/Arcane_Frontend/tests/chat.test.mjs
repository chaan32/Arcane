import assert from "node:assert/strict";
import test from "node:test";
import { countUnreadReceivedMessages, mergeChatHistory, mergeRoomUpdate, applyReadReceipt } from "../lib/chatRoomState.ts";
const message = (id, sender = "other", read = false) => ({ id: String(id), sender: {id: sender}, read,
  createdAt: "2026-12-01T12:00:00", content: "hello", roomId: "1" });
const summary = {id: "1", historyLoaded: false, unreadCount: 7, messages: [message(2, "me")]};
test("summary uses aggregate unread count even when the last message is mine", () => {
  assert.equal(countUnreadReceivedMessages(summary, "me", {"1": "2026-12-02"}), 7);
});
test("full history counts only unread received messages", () => {
  const room = {...summary, historyLoaded: true, unreadCount: null, messages: [message(1),message(2,"me"),message(3,"other",true)]};
  assert.equal(countUnreadReceivedMessages(room, "me", {}), 1);
});
test("history fetch preserves new socket messages and sorts tied timestamps by numeric ID", () => {
  const current = {...summary, messages: [message(2), message(10)]};
  const detail = {...summary, historyLoaded: true, messages: [message(1),message(2,"other",true)]};
  const result = mergeChatHistory(current, detail);
  assert.deepEqual(result.messages.map(m => m.id), ["1","2","10"]);
  assert.equal(result.messages[1].read, true);
  assert.equal(result.historyLoaded, true);
  assert.equal(mergeChatHistory(result, detail), result);
});

test("older pages keep live messages and carry the next cursor", () => {
  const current={...summary, historyLoaded:true, messages:[message(51),message(52)]};
  const page={...summary, historyLoaded:true, hasMore:true, nextBeforeId:"1", messages:[message(1),message(51)]};
  const result=mergeChatHistory(current,page,true);
  assert.deepEqual(result.messages.map(m=>m.id),["1","51","52"]);
  assert.equal(result.nextBeforeId,"1");
});
test("room summary never replaces already loaded history", () => {
  const current={...summary, historyLoaded:true, hasMore:true, nextBeforeId:"1", messages:[message(1),message(2)]};
  const result=mergeRoomUpdate(current,{...summary,messages:[message(3)]});
  assert.deepEqual(result.messages.map(m=>m.id),["1","2","3"]);
  assert.equal(result.historyLoaded,true);
  assert.equal(result.nextBeforeId,"1");
});
test("read receipt applies only through its boundary and survives older page loading", () => {
  const room={...summary,historyLoaded:true,messages:[message(50,"me"),message(51,"me")]};
  const receipt={roomId:"1",readerId:"other",throughMessageId:"50",unreadCount:0};
  const updated=applyReadReceipt(room,receipt,"me");
  assert.equal(updated.messages[0].read,true);assert.equal(updated.messages[1].read,false);
  const older=mergeChatHistory(updated,{...summary,messages:[message(1,"me")]},true);
  assert.equal(older.messages[0].read,true);
  assert.equal(applyReadReceipt(updated,{...receipt,throughMessageId:"49"},"me"),updated);
});

test("late summaries and duplicate receipts do not resurrect unread messages", () => {
  const receipt={roomId:"1",readerId:"me",throughMessageId:"2",unreadCount:0};
  const read=applyReadReceipt(summary,receipt,"me");
  assert.equal(mergeRoomUpdate(read,summary,"me").unreadCount,0);
  const withNew={...read,unreadCount:1,messages:[...read.messages,message(3)]};
  assert.equal(applyReadReceipt(withNew,receipt,"me").unreadCount,1);
});
