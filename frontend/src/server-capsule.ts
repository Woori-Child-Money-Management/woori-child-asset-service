import type { DashboardChild, ServerFamily } from './be2FinanceApi';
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

export type CapsulePlanSnapshot = {
  planId: string; revision: number; goalName: string; targetAmountKrw: number;
  targetDate: string; monthlyContributionKrw: number;
};
export type FinancialCapsule = {
  id: string; childId: string; title: string; text: string; savedAt: string;
  openDate: string | null; snapshot: CapsulePlanSnapshot | null;
};
export const financialCapsuleKey = (family: ServerFamily) => `woori:financial-capsules:v2:${family.familyId}:${family.guardianId}`;

export function validCapsuleDate(value: unknown): value is string {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const date = new Date(`${value}T00:00:00Z`);
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value;
}

export function snapshotCapsulePlan(child: DashboardChild): CapsulePlanSnapshot | null {
  if (!child.planId || !Number.isInteger(child.revision) || child.revision! < 1 || !child.goal
    || !child.goal.goalName.trim() || !Number.isSafeInteger(child.goal.targetAmountKrw) || child.goal.targetAmountKrw <= 0
    || !validCapsuleDate(child.goal.targetDate) || !Number.isSafeInteger(child.confirmedMonthlyContributionKrw)
    || child.confirmedMonthlyContributionKrw! < 0) return null;
  return { planId: child.planId, revision: child.revision!, goalName: child.goal.goalName,
    targetAmountKrw: child.goal.targetAmountKrw, targetDate: child.goal.targetDate,
    monthlyContributionKrw: child.confirmedMonthlyContributionKrw! };
}

function validSnapshot(value: unknown): value is CapsulePlanSnapshot {
  if (!value || typeof value !== 'object') return false;
  const p = value as CapsulePlanSnapshot;
  return typeof p.planId === 'string' && !!p.planId && Number.isInteger(p.revision) && p.revision > 0
    && typeof p.goalName === 'string' && !!p.goalName.trim() && Number.isSafeInteger(p.targetAmountKrw) && p.targetAmountKrw > 0
    && validCapsuleDate(p.targetDate) && Number.isSafeInteger(p.monthlyContributionKrw) && p.monthlyContributionKrw >= 0;
}

function validCapsule(value: unknown): value is FinancialCapsule {
  if (!value || typeof value !== 'object') return false;
  const item = value as FinancialCapsule;
  return typeof item.id === 'string' && !!item.id && typeof item.childId === 'string' && !!item.childId
    && typeof item.title === 'string' && !!item.title.trim() && item.title.length <= 80
    && typeof item.text === 'string' && !!item.text.trim() && item.text.length <= 1000
    && typeof item.savedAt === 'string' && Number.isFinite(Date.parse(item.savedAt))
    && (item.openDate === null || validCapsuleDate(item.openDate))
    && (item.snapshot === null || validSnapshot(item.snapshot));
}

export function readFinancialCapsules(storage: Pick<Storage, 'getItem'>, family: ServerFamily): FinancialCapsule[] {
  const raw = storage.getItem(financialCapsuleKey(family));
  let entries: FinancialCapsule[] = [];
  if (raw !== null) {
    const data: unknown = JSON.parse(raw);
    if (!data || typeof data !== 'object' || !('version' in data) || data.version !== 2 || !('entries' in data)
      || !Array.isArray(data.entries) || !data.entries.every(validCapsule)) throw new Error('저장된 캡슐을 읽을 수 없어요.');
    entries = data.entries;
    if (new Set(entries.map((entry) => entry.id)).size !== entries.length) throw new Error('중복된 캡슐 기록이에요.');
  }
  // Keep v1 untouched and bring each old letter into the archive exactly once.
  for (const [childId, note] of Object.entries(readCapsuleNotes(storage, family))) {
    const id = `legacy:${childId}`;
    if (!entries.some((entry) => entry.id === id) && note.text.trim()) {
      entries.push({ id, childId, title: '이전에 남긴 마음', text: note.text, savedAt: note.savedAt, openDate: null, snapshot: null });
    }
  }
  return entries;
}

export function appendFinancialCapsule(storage: Pick<Storage, 'getItem' | 'setItem'>, family: ServerFamily, entry: FinancialCapsule): FinancialCapsule[] {
  if (!validCapsule(entry) || !entry.snapshot || !entry.openDate) throw new Error('자금 계획과 편지, 열어볼 날을 확인해 주세요.');
  const entries = readFinancialCapsules(storage, family);
  if (entries.some((item) => item.id === entry.id)) throw new Error('이미 저장한 캡슐이에요.');
  const updated = [...entries, structuredClone(entry)];
  storage.setItem(financialCapsuleKey(family), JSON.stringify({ version: 2, entries: updated }));
  return updated;
}
