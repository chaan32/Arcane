import type { ChatRoom, ChatMessage, ChatReadReceipt } from "../types/community";
type ChatReadState = Record<string, string>;

export const countUnreadReceivedMessages = (
  room: ChatRoom,
  userId: string,
  readState: ChatReadState
) => {
  if (room.unreadCount != null) return room.unreadCount;
  const lastReadAt = readState[room.id] ? new Date(readState[room.id]).getTime() : 0;

  return room.messages.filter((chatMessage) => {
    if (chatMessage.sender.id === userId) return false;

    if (chatMessage.read === true) return false;

    const messageCreatedAt = new Date(chatMessage.createdAt).getTime();
    if (lastReadAt > 0 && messageCreatedAt <= lastReadAt) return false;

    return chatMessage.read === false || lastReadAt === 0;
  }).length;
};

const compareIds = (a: string, b: string) => a.localeCompare(b, undefined, { numeric: true });
const persisted = (id: string) => /^\d+$/.test(id);
const mergeMessages = (older: ChatMessage[], newer: ChatMessage[]): ChatMessage[] => {
  const byId = new Map(older.map((item) => [item.id, item]));
  newer.forEach((item) => {
    const previous = byId.get(item.id);
    byId.set(item.id, { ...item, read: previous?.read === true || item.read === true });
    if (persisted(item.id)) {
      for (const [id, pending] of byId) {
        if (id.startsWith("pending-") && pending.sender.id === item.sender.id && pending.content === item.content) byId.delete(id);
      }
    }
  });
  return [...byId.values()].sort((a, b) => persisted(a.id) && persisted(b.id)
    ? compareIds(a.id, b.id) : a.createdAt.localeCompare(b.createdAt));
};
const applyWatermarks = (room: ChatRoom): ChatRoom => ({ ...room, messages: room.messages.map((m) => ({ ...m,
  read: m.read === true || Object.entries(room.readThroughByUser ?? {}).some(([reader, id]) =>
    m.sender.id !== reader && persisted(m.id) && compareIds(m.id, id) <= 0) })) });

export const mergeChatHistory = (current: ChatRoom, page: ChatRoom, older = false): ChatRoom => {
  if (current.id !== page.id || (!older && current.historyLoaded !== false)) return current;
  return applyWatermarks({ ...page, ...current, historyLoaded: true,
    hasMore: page.hasMore, nextBeforeId: page.nextBeforeId,
    messages: mergeMessages(page.messages, current.messages) });
};

export const mergeRoomUpdate = (current: ChatRoom | undefined, update: ChatRoom, currentUserId?: string): ChatRoom => {
  if (!current) return update;
  const incomingId = update.messages.at(-1)?.id;
  const latestId = current.messages.filter(m => persisted(m.id)).at(-1)?.id;
  const readThrough = currentUserId ? current.readThroughByUser?.[currentUserId] : undefined;
  const stale = incomingId && ((latestId && compareIds(incomingId, latestId) < 0) ||
    (readThrough && compareIds(incomingId, readThrough) <= 0));
  return applyWatermarks({ ...current, ...update,
    unreadCount: stale ? current.unreadCount : update.unreadCount,
    updatedAt: latestId && incomingId && compareIds(incomingId, latestId) < 0 ? current.updatedAt : update.updatedAt,
    historyLoaded: current.historyLoaded, hasMore: current.hasMore, nextBeforeId: current.nextBeforeId,
    readThroughByUser: current.readThroughByUser,
    messages: mergeMessages(current.messages, update.messages) });
};

export const applyReadReceipt = (room: ChatRoom, receipt: ChatReadReceipt, currentUserId: string): ChatRoom => {
  if (room.id !== receipt.roomId) return room;
  const previous = room.readThroughByUser?.[receipt.readerId];
  if (previous && compareIds(previous, receipt.throughMessageId) >= 0) return room;
  return applyWatermarks({ ...room,
    unreadCount: receipt.readerId === currentUserId ? receipt.unreadCount : room.unreadCount,
    readThroughByUser: { ...room.readThroughByUser, [receipt.readerId]: receipt.throughMessageId } });
};
