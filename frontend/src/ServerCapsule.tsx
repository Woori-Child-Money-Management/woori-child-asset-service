import { useEffect, useMemo, useState } from 'react';
import { Button, Notice } from './components';
import { financeApi, type RegisteredChild, type ServerFamily } from './be2FinanceApi';
import type { FlowProps } from './Registration';
import { readCapsuleNotes, saveCapsuleNote, type CapsuleNotes } from './server-capsule';

export default function ServerCapsule({ family, selectedChildId, footer, notify, back }: {
  family: ServerFamily; selectedChildId?: string; footer: FlowProps['footer'];
  notify: FlowProps['notify']; back: () => void;
}) {
  const api = useMemo(() => financeApi(family.guardianId, family.familyId), [family.guardianId, family.familyId]);
  const [children, setChildren] = useState<RegisteredChild[]>();
  const [selected, setSelected] = useState(selectedChildId);
  const [local, setLocal] = useState<{ notes: CapsuleNotes; issue: string }>(() => {
    try { return { notes: readCapsuleNotes(localStorage, family), issue: '' }; }
    catch { return { notes: {}, issue: '이 기기의 기록을 읽지 못했어요. 브라우저의 저장 공간 설정을 확인해 주세요.' }; }
  });
  const notes = local.notes;
  const storageIssue = local.issue;
  const [drafts, setDrafts] = useState<Record<string, string>>({});
  const [issue, setIssue] = useState('');
  const [version, setVersion] = useState(0);
  useEffect(() => {
    let active = true;
    api.children().then(({ items }) => { if (active) { setChildren(items); setIssue(''); } })
      .catch(() => { if (active) setIssue('아이 정보를 불러오지 못했어요. 다시 시도해 주세요.'); });
    return () => { active = false; };
  }, [api, version]);
  if (issue) return <><Notice warning>{issue}</Notice><Button onClick={() => setVersion(value => value + 1)}>다시 조회하기</Button></>;
  if (!children) return <p role="status">서버에서 아이 정보를 불러오고 있어요.</p>;
  const child = children.find(item => item.childId === selected) ?? children[0];
  if (!child) return <><h1 className="won-detail-title">먼저 아이를<br />등록해 주세요.</h1>{footer('홈으로 돌아가기', back)}</>;
  const saved = notes[child.childId];
  const text = drafts[child.childId] ?? saved?.text ?? '';
  const save = () => {
    try {
      const updated = saveCapsuleNote(localStorage, family, child.childId, text, new Date().toISOString());
      setLocal({ notes: updated, issue: '' });
      setDrafts(current => { const next = { ...current }; delete next[child.childId]; return next; });
      notify(`${child.displayName}에게 남기는 마음을 이 기기에 기록했어요.`);
    } catch { setLocal(current => ({ ...current, issue: '기록을 저장하지 못했어요. 작성한 내용은 그대로 있으니 저장 공간 설정을 확인해 주세요.' })); }
  };
  return <>
    {children.length > 1 && <div className="won-service-tabs" role="tablist" aria-label="자녀 선택">
      {children.map(item => <button type="button" key={item.childId} role="tab" aria-selected={item.childId === child.childId}
        className={item.childId === child.childId ? 'active' : ''} onClick={() => setSelected(item.childId)}>{item.displayName}</button>)}
    </div>}
    <p className="won-detail-sub">돈과 함께, 마음도 차곡차곡</p>
    <h1 className="won-detail-title">{child.displayName}에게 남기는<br />오늘의 마음</h1>
    <p className="won-detail-description">아이의 내일을 준비하며, 짧은 편지를 남겨보세요.</p>
    <label className="capsule-field"><span>아이에게 전할 말</span>
      <textarea value={text} maxLength={1000} rows={7} placeholder="네가 하고 싶은 일을 마음껏 선택할 수 있기를 바라며…"
        onChange={event => setDrafts(current => ({ ...current, [child.childId]: event.target.value }))} />
      <small>{text.length}/1000{saved?.savedAt && ` · 마지막 기록 ${new Date(saved.savedAt).toLocaleDateString('ko-KR')}`}</small>
    </label>
    {storageIssue && <div role="alert"><Notice warning>{storageIssue}</Notice></div>}
    <Notice>서버에 등록된 아이에게 쓰는 모의 기록이에요. 메시지는 이 기기의 현재 보호자에게만 저장돼요. 가족 공유나 예약 발송은 이루어지지 않아요.</Notice>
    {footer(saved ? '기록 고치기' : '기록 남기기', save, !text.trim() || text.trim() === saved?.text)}
  </>;
}
