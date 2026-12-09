import type { ServerFamily } from './be2FinanceApi';
export type CapsuleNote = { text: string; savedAt: string };
export type CapsuleNotes = Record<string, CapsuleNote>;
export const capsuleStorageKey = (family: ServerFamily) => `woori:server-capsules:v1:${family.familyId}:${family.guardianId}`;
export function readCapsuleNotes(storage: Pick<Storage, 'getItem'>, family: ServerFamily): CapsuleNotes {
  const raw = storage.getItem(capsuleStorageKey(family));
  if (!raw) return {};
  const value: unknown = JSON.parse(raw);
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw new Error('저장된 기록을 읽을 수 없어요.');
  const result: CapsuleNotes = {};
  for (const [id, note] of Object.entries(value)) {
    if (note && typeof note === 'object' && typeof note.text === 'string' && typeof note.savedAt === 'string') {
      result[id] = { text: note.text.slice(0, 1000), savedAt: note.savedAt };
    }
  }
  return result;
}
export function saveCapsuleNote(storage: Pick<Storage, 'getItem' | 'setItem'>, family: ServerFamily,
  childId: string, text: string, savedAt: string): CapsuleNotes {
  if (!childId || !text.trim()) throw new Error('아이와 메시지를 확인해 주세요.');
  const notes = { ...readCapsuleNotes(storage, family), [childId]: { text: text.trim().slice(0, 1000), savedAt } };
  storage.setItem(capsuleStorageKey(family), JSON.stringify(notes));
  return notes;
}
