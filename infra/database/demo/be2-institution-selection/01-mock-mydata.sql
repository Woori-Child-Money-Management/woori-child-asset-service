-- Optional local seed of bank and card responses. No synthetic bank/card matching hints.
SET NAMES utf8mb4;
START TRANSACTION;

INSERT INTO mock_subjects (subject_key) VALUES
  ('DEMO26S-MOM'),
  ('DEMO26S-DAD')
ON DUPLICATE KEY UPDATE id=mock_subjects.id;

INSERT INTO mock_institutions (institution_code,sector) VALUES
  ('DEMO_WOORI_BANK', 'BANK'),
  ('DEMO_SHINHAN_BANK', 'BANK'),
  ('DEMO_KB_BANK', 'BANK'),
  ('DEMO_IBK_BANK', 'BANK'),
  ('DEMO_WOORI_CARD', 'CARD'),
  ('DEMO_SHINHAN_CARD', 'CARD')
ON DUPLICATE KEY UPDATE id=mock_institutions.id;

SET @mom=(SELECT id FROM mock_subjects WHERE subject_key='DEMO26S-MOM');
SET @dad=(SELECT id FROM mock_subjects WHERE subject_key='DEMO26S-DAD');
SET @DEMO_WOORI_BANK=(SELECT id FROM mock_institutions WHERE institution_code='DEMO_WOORI_BANK');
SET @DEMO_SHINHAN_BANK=(SELECT id FROM mock_institutions WHERE institution_code='DEMO_SHINHAN_BANK');
SET @DEMO_KB_BANK=(SELECT id FROM mock_institutions WHERE institution_code='DEMO_KB_BANK');
SET @DEMO_IBK_BANK=(SELECT id FROM mock_institutions WHERE institution_code='DEMO_IBK_BANK');
SET @DEMO_WOORI_CARD=(SELECT id FROM mock_institutions WHERE institution_code='DEMO_WOORI_CARD');
SET @DEMO_SHINHAN_CARD=(SELECT id FROM mock_institutions WHERE institution_code='DEMO_SHINHAN_CARD');

INSERT INTO mock_bank_accounts (subject_id,institution_id,account_key,currency_code,account_num) VALUES
  (@mom, @DEMO_WOORI_BANK, 'DEMO26S-MA', 'KRW', '990000001021'),
  (@mom, @DEMO_SHINHAN_BANK, 'DEMO26S-MB', 'KRW', '990000004832'),
  (@mom, @DEMO_KB_BANK, 'DEMO26S-MC', 'KRW', '990000007164'),
  (@mom, @DEMO_IBK_BANK, 'DEMO26S-MD', 'KRW', '990000002908'),
  (@dad, @DEMO_WOORI_BANK, 'DEMO26S-DA', 'KRW', '990000002013'),
  (@dad, @DEMO_SHINHAN_BANK, 'DEMO26S-DB', 'KRW', '990000006527'),
  (@dad, @DEMO_KB_BANK, 'DEMO26S-DC', 'KRW', '990000003095')
AS seeded ON DUPLICATE KEY UPDATE account_num=seeded.account_num;

INSERT INTO mock_cards (subject_id,institution_id,card_key,card_num) VALUES
  (@mom, @DEMO_WOORI_CARD, 'DEMO26S-MX', '000000******7142'),
  (@dad, @DEMO_SHINHAN_CARD, 'DEMO26S-DX', '000000******5238')
AS seeded ON DUPLICATE KEY UPDATE card_num=seeded.card_num;

SET @MA=(SELECT id FROM mock_bank_accounts WHERE subject_id=@mom AND institution_id=@DEMO_WOORI_BANK AND account_key='DEMO26S-MA');
SET @MB=(SELECT id FROM mock_bank_accounts WHERE subject_id=@mom AND institution_id=@DEMO_SHINHAN_BANK AND account_key='DEMO26S-MB');
SET @MC=(SELECT id FROM mock_bank_accounts WHERE subject_id=@mom AND institution_id=@DEMO_KB_BANK AND account_key='DEMO26S-MC');
SET @MD=(SELECT id FROM mock_bank_accounts WHERE subject_id=@mom AND institution_id=@DEMO_IBK_BANK AND account_key='DEMO26S-MD');
SET @DA=(SELECT id FROM mock_bank_accounts WHERE subject_id=@dad AND institution_id=@DEMO_WOORI_BANK AND account_key='DEMO26S-DA');
SET @DB=(SELECT id FROM mock_bank_accounts WHERE subject_id=@dad AND institution_id=@DEMO_SHINHAN_BANK AND account_key='DEMO26S-DB');
SET @DC=(SELECT id FROM mock_bank_accounts WHERE subject_id=@dad AND institution_id=@DEMO_KB_BANK AND account_key='DEMO26S-DC');

SET @MX=(SELECT id FROM mock_cards WHERE subject_id=@mom AND institution_id=@DEMO_WOORI_CARD AND card_key='DEMO26S-MX');
SET @DX=(SELECT id FROM mock_cards WHERE subject_id=@dad AND institution_id=@DEMO_SHINHAN_CARD AND card_key='DEMO26S-DX');

-- 기존 시연 DB에 다시 적재할 때 카드로 이전한 전기요금 세 건만 제거한다.
DELETE FROM mock_bank_transactions
WHERE account_id=@DC AND source_row_key IN ('DC-2026-12-044', 'DC-2027-01-055', 'DC-2027-02-066');

-- 이전 시연 데이터의 1월 용역비를 11월 거래로 옮긴다.
DELETE FROM mock_bank_transactions WHERE account_id=@MB AND source_row_key='MB-2027-01-SIDE';

INSERT INTO mock_bank_transactions (account_id,source_row_key,transaction_number,transaction_date,transaction_at,direction,original_type_code,method,currency_code,amount_krw,balance_after_krw,memo) VALUES
  (@MA, 'MA-2026-09-001', 'MA-2026-09-001', '2026-09-02', '2026-09-02 09:15:04', 'IN', '03', '자동이체', 'KRW', 2500000, 6500000, '한들회사 9월 급여'),
  (@DA, 'DA-2026-09-002', 'DA-2026-09-002', '2026-09-02', '2026-09-02 09:22:47', 'IN', '03', '자동이체', 'KRW', 2500000, 3000000, '푸른상사 9월 급여'),
  (@MB, 'MB-2026-09-003', 'MB-2026-09-003', '2026-09-04', '2026-09-04 09:00:00', 'OUT', '02', '자동이체', 'KRW', 1800000, 14200000, '별빛빌라 9월 월세'),
  (@DB, 'DB-2026-09-004', 'DB-2026-09-004', '2026-09-06', '2026-09-06 09:00:00', 'OUT', '02', '자동이체', 'KRW', 1300000, 10700000, '한결캐피탈 9월 대출상환'),
  (@DC, 'DC-2026-09-005', 'DC-2026-09-005', '2026-09-08', '2026-09-08 09:00:00', 'OUT', '02', '자동이체', 'KRW', 600000, 5900000, '푸른숲 돌봄센터 9월 수강료'),
  (@MA, 'MA-2026-09-006', 'MA-2026-09-006', '2026-09-10', '2026-09-10 09:00:00', 'OUT', '02', '자동이체', 'KRW', 300000, 6200000, '안심라이프 9월 보험료'),
  (@DA, 'DA-2026-09-007', 'DA-2026-09-007', '2026-09-15', '2026-09-15 09:00:00', 'OUT', '02', '자동이체', 'KRW', 150000, 2850000, '동네텔 9월 통신비'),
  (@DC, 'DC-2026-09-008', 'DC-2026-09-008', '2026-09-18', '2026-09-18 09:00:00', 'OUT', '02', '자동이체', 'KRW', 100000, 5800000, '한국전력 9월 전기요금'),
  (@MA, 'MA-2026-09-009', 'MA-2026-09-009', '2026-09-22', '2026-09-22 09:00:00', 'OUT', '02', '자동이체', 'KRW', 66680, 6133320, '우리카드 카드대금'),
  (@DA, 'DA-2026-09-010', 'DA-2026-09-010', '2026-09-22', '2026-09-22 09:00:00', 'OUT', '02', '자동이체', 'KRW', 59500, 2790500, '신한카드 카드대금'),
  (@MB, 'MB-2026-09-011', 'MB-2026-09-011', '2026-09-25', '2026-09-25 09:00:00', 'OUT', '02', '자동이체', 'KRW', 250000, 13950000, '그린빌 9월 아파트'),
  (@MA, 'MA-2026-10-012', 'MA-2026-10-012', '2026-10-02', '2026-10-02 09:15:04', 'IN', '03', '자동이체', 'KRW', 2500000, 8633320, '한들회사 10월 급여'),
  (@DA, 'DA-2026-10-013', 'DA-2026-10-013', '2026-10-02', '2026-10-02 09:22:47', 'IN', '03', '자동이체', 'KRW', 2500000, 5290500, '푸른상사 10월 월급'),
  (@MB, 'MB-2026-10-014', 'MB-2026-10-014', '2026-10-04', '2026-10-04 09:00:00', 'OUT', '02', '자동이체', 'KRW', 1800000, 12150000, '별빛빌라 10월 월세'),
  (@DB, 'DB-2026-10-015', 'DB-2026-10-015', '2026-10-06', '2026-10-06 09:00:00', 'OUT', '02', '자동이체', 'KRW', 1300000, 9400000, '한결캐피탈 10월 대출상환'),
  (@DC, 'DC-2026-10-016', 'DC-2026-10-016', '2026-10-08', '2026-10-08 09:00:00', 'OUT', '02', '자동이체', 'KRW', 600000, 5200000, '푸른숲 돌봄센터 10월 수강료'),
  (@MA, 'MA-2026-10-017', 'MA-2026-10-017', '2026-10-10', '2026-10-10 09:00:00', 'OUT', '02', '자동이체', 'KRW', 300000, 8333320, '안심라이프 10월 보험료'),
  (@MA, 'MA-2026-10-018', 'MA-2026-10-018', '2026-10-13', '2026-10-13 10:10:00', 'OUT', '02', '계좌이체', 'KRW', 120000, 8213320, '국민 이서윤 비상금'),
  (@MC, 'MC-2026-10-019', 'MC-2026-10-019', '2026-10-13', '2026-10-13 10:10:01', 'IN', '03', '계좌이체', 'KRW', 120000, 2120000, '우리 이서윤'),
  (@DA, 'DA-2026-10-020', 'DA-2026-10-020', '2026-10-15', '2026-10-15 09:00:00', 'OUT', '02', '자동이체', 'KRW', 150000, 5140500, '동네텔 10월 통신비'),
  (@DC, 'DC-2026-10-021', 'DC-2026-10-021', '2026-10-18', '2026-10-18 09:00:00', 'OUT', '02', '자동이체', 'KRW', 100000, 5100000, '한국전력 10월 전기요금'),
  (@MA, 'MA-2026-10-022', 'MA-2026-10-022', '2026-10-20', '2026-10-20 09:00:00', 'OUT', '02', '자동이체', 'KRW', 88060, 8125260, '우리카드 카드대금'),
  (@DA, 'DA-2026-10-023', 'DA-2026-10-023', '2026-10-20', '2026-10-20 09:00:00', 'OUT', '02', '자동이체', 'KRW', 67900, 5072600, '신한카드 카드대금'),
  (@MD, 'MD-2026-10-024', 'MD-2026-10-024', '2026-10-23', '2026-10-23 09:00:00', 'IN', '03', '계좌이체', 'KRW', 150000, 1150000, '개인용돈 이체'),
  (@MB, 'MB-2026-10-025', 'MB-2026-10-025', '2026-10-25', '2026-10-25 09:00:00', 'OUT', '02', '자동이체', 'KRW', 250000, 11900000, '그린빌 10월 아파트'),
  (@MA, 'MA-2026-11-026', 'MA-2026-11-026', '2026-11-03', '2026-11-03 09:15:04', 'IN', '03', '자동이체', 'KRW', 2500000, 10625260, '한들회사 11월 급여'),
  (@DA, 'DA-2026-11-027', 'DA-2026-11-027', '2026-11-03', '2026-11-03 09:22:47', 'IN', '03', '자동이체', 'KRW', 2500000, 7572600, '푸른상사 11월 급여'),
  (@MB, 'MB-2026-11-028', 'MB-2026-11-028', '2026-11-04', '2026-11-04 09:00:00', 'OUT', '02', '자동이체', 'KRW', 1800000, 10100000, '별빛빌라 11월 월세'),
  (@DB, 'DB-2026-11-029', 'DB-2026-11-029', '2026-11-06', '2026-11-06 09:00:00', 'OUT', '02', '자동이체', 'KRW', 1300000, 8100000, '한결캐피탈 11월 대출상환'),
  (@DC, 'DC-2026-11-030', 'DC-2026-11-030', '2026-11-08', '2026-11-08 09:00:00', 'OUT', '02', '자동이체', 'KRW', 600000, 4500000, '푸른숲 돌봄센터 11월 수강료'),
  (@MA, 'MA-2026-11-031', 'MA-2026-11-031', '2026-11-10', '2026-11-10 09:00:00', 'OUT', '02', '자동이체', 'KRW', 300000, 10325260, '안심라이프 11월 보험료'),
  (@MB, 'MB-2026-11-SIDE', 'MB-2026-11-SIDE', '2026-11-12', '2026-11-12 14:15:00', 'IN', '03', '계좌이체', 'KRW', 180000, 10280000, '다온교육 용역비'),
  (@DA, 'DA-2026-11-032', 'DA-2026-11-032', '2026-11-15', '2026-11-15 09:00:00', 'OUT', '02', '자동이체', 'KRW', 150000, 7422600, '동네텔 11월 통신비'),
  (@DC, 'DC-2026-11-033', 'DC-2026-11-033', '2026-11-18', '2026-11-18 09:00:00', 'OUT', '02', '자동이체', 'KRW', 100000, 4400000, '한국전력 11월 전기요금'),
  (@MA, 'MA-2026-11-034', 'MA-2026-11-034', '2026-11-20', '2026-11-20 09:00:00', 'OUT', '02', '자동이체', 'KRW', 77870, 10247390, '우리카드 카드대금'),
  (@DA, 'DA-2026-11-035', 'DA-2026-11-035', '2026-11-20', '2026-11-20 09:00:00', 'OUT', '02', '자동이체', 'KRW', 56400, 7366200, '신한카드 카드대금'),
  (@MB, 'MB-2026-11-036', 'MB-2026-11-036', '2026-11-25', '2026-11-25 09:00:00', 'OUT', '02', '자동이체', 'KRW', 250000, 10030000, '그린빌 11월 아파트'),
  (@MA, 'MA-2026-12-037', 'MA-2026-12-037', '2026-12-02', '2026-12-02 09:15:04', 'IN', '03', '자동이체', 'KRW', 2500000, 12747390, '한들회사 12월 급여'),
  (@DA, 'DA-2026-12-038', 'DA-2026-12-038', '2026-12-02', '2026-12-02 09:22:47', 'IN', '03', '자동이체', 'KRW', 2500000, 9866200, '푸른상사 12월 월급'),
  (@MB, 'MB-2026-12-039', 'MB-2026-12-039', '2026-12-04', '2026-12-04 09:00:00', 'OUT', '02', '자동이체', 'KRW', 1800000, 8230000, '별빛빌라 12월 월세'),
  (@DB, 'DB-2026-12-040', 'DB-2026-12-040', '2026-12-06', '2026-12-06 09:00:00', 'OUT', '02', '자동이체', 'KRW', 1300000, 6800000, '한결캐피탈 12월 대출상환'),
  (@DC, 'DC-2026-12-041', 'DC-2026-12-041', '2026-12-08', '2026-12-08 09:00:00', 'OUT', '02', '자동이체', 'KRW', 600000, 3800000, '푸른숲 돌봄센터 12월 수강료'),
  (@MA, 'MA-2026-12-042', 'MA-2026-12-042', '2026-12-10', '2026-12-10 09:00:00', 'OUT', '02', '자동이체', 'KRW', 300000, 12447390, '안심라이프 12월 보험료'),
  (@DA, 'DA-2026-12-043', 'DA-2026-12-043', '2026-12-15', '2026-12-15 09:00:00', 'OUT', '02', '자동이체', 'KRW', 150000, 9716200, '동네텔 12월 통신비'),
  (@MA, 'MA-2026-12-045', 'MA-2026-12-045', '2026-12-21', '2026-12-21 09:00:00', 'OUT', '02', '자동이체', 'KRW', 76960, 12370430, '우리카드 카드대금'),
  (@DA, 'DA-2026-12-046', 'DA-2026-12-046', '2026-12-21', '2026-12-21 09:00:00', 'OUT', '02', '자동이체', 'KRW', 216600, 9499600, '신한카드 카드대금'),
  (@MB, 'MB-2026-12-047', 'MB-2026-12-047', '2026-12-25', '2026-12-25 09:00:00', 'OUT', '02', '자동이체', 'KRW', 250000, 7980000, '그린빌 12월 관리비'),
  (@MA, 'MA-2027-01-048', 'MA-2027-01-048', '2027-01-02', '2027-01-02 09:15:04', 'IN', '03', '자동이체', 'KRW', 2500000, 14870430, '한들회사 1월 급여'),
  (@DA, 'DA-2027-01-049', 'DA-2027-01-049', '2027-01-02', '2027-01-02 09:22:47', 'IN', '03', '자동이체', 'KRW', 2500000, 11999600, '푸른상사 1월 급여'),
  (@MB, 'MB-2027-01-050', 'MB-2027-01-050', '2027-01-04', '2027-01-04 09:00:00', 'OUT', '02', '자동이체', 'KRW', 1800000, 6180000, '별빛빌라 1월 월세'),
  (@DB, 'DB-2027-01-051', 'DB-2027-01-051', '2027-01-06', '2027-01-06 09:00:00', 'OUT', '02', '자동이체', 'KRW', 1300000, 5500000, '한결캐피탈 1월 대출상환'),
  (@DC, 'DC-2027-01-052', 'DC-2027-01-052', '2027-01-08', '2027-01-08 09:00:00', 'OUT', '02', '자동이체', 'KRW', 600000, 3200000, '푸른숲 돌봄센터 1월 수강료'),
  (@MA, 'MA-2027-01-053', 'MA-2027-01-053', '2027-01-10', '2027-01-10 09:00:00', 'OUT', '02', '자동이체', 'KRW', 300000, 14570430, '안심라이프 1월 보험료'),
  (@DA, 'DA-2027-01-054', 'DA-2027-01-054', '2027-01-15', '2027-01-15 09:00:00', 'OUT', '02', '자동이체', 'KRW', 150000, 11849600, '동네텔 1월 통신비'),
  (@MA, 'MA-2027-01-056', 'MA-2027-01-056', '2027-01-20', '2027-01-20 09:00:00', 'OUT', '02', '자동이체', 'KRW', 130610, 14439820, '우리카드 카드대금'),
  (@DA, 'DA-2027-01-057', 'DA-2027-01-057', '2027-01-20', '2027-01-20 09:00:00', 'OUT', '02', '자동이체', 'KRW', 249000, 11600600, '신한카드 카드대금'),
  (@MB, 'MB-2027-01-058', 'MB-2027-01-058', '2027-01-25', '2027-01-25 09:00:00', 'OUT', '02', '자동이체', 'KRW', 250000, 5930000, '그린빌 1월 관리비'),
  (@MA, 'MA-2027-02-059', 'MA-2027-02-059', '2027-02-02', '2027-02-02 09:15:04', 'IN', '03', '자동이체', 'KRW', 2500000, 16939820, '한들회사 2월 급여'),
  (@DA, 'DA-2027-02-060', 'DA-2027-02-060', '2027-02-02', '2027-02-02 09:22:47', 'IN', '03', '자동이체', 'KRW', 2500000, 14100600, '푸른상사 2월 월급'),
  (@MB, 'MB-2027-02-061', 'MB-2027-02-061', '2027-02-04', '2027-02-04 09:00:00', 'OUT', '02', '자동이체', 'KRW', 1800000, 4130000, '별빛빌라 2월 월세'),
  (@DB, 'DB-2027-02-062', 'DB-2027-02-062', '2027-02-06', '2027-02-06 09:00:00', 'OUT', '02', '자동이체', 'KRW', 1300000, 4200000, '한결캐피탈 2월 대출상환'),
  (@DC, 'DC-2027-02-063', 'DC-2027-02-063', '2027-02-08', '2027-02-08 09:00:00', 'OUT', '02', '자동이체', 'KRW', 600000, 2600000, '푸른숲 돌봄센터 2월 수강료'),
  (@MA, 'MA-2027-02-064', 'MA-2027-02-064', '2027-02-10', '2027-02-10 09:00:00', 'OUT', '02', '자동이체', 'KRW', 300000, 16639820, '안심라이프 2월 보험료'),
  (@DA, 'DA-2027-02-065', 'DA-2027-02-065', '2027-02-15', '2027-02-15 09:00:00', 'OUT', '02', '자동이체', 'KRW', 150000, 13950600, '동네텔 2월 통신비'),
  (@MA, 'MA-2027-02-067', 'MA-2027-02-067', '2027-02-20', '2027-02-20 09:00:00', 'OUT', '02', '자동이체', 'KRW', 113840, 16525980, '우리카드 카드대금'),
  (@DA, 'DA-2027-02-068', 'DA-2027-02-068', '2027-02-20', '2027-02-20 09:00:00', 'OUT', '02', '자동이체', 'KRW', 273000, 13677600, '신한카드 카드대금'),
  (@MB, 'MB-2027-02-069', 'MB-2027-02-069', '2027-02-25', '2027-02-25 09:00:00', 'OUT', '02', '자동이체', 'KRW', 250000, 3880000, '그린빌 2월 관리비')
AS seeded ON DUPLICATE KEY UPDATE amount_krw=seeded.amount_krw, balance_after_krw=seeded.balance_after_krw,
  memo=seeded.memo, transaction_at=IF(seeded.source_row_key='MC-2026-10-019', seeded.transaction_at,
      mock_bank_transactions.transaction_at);

INSERT INTO mock_card_statements (card_id,statement_key,billing_month,billed_total_krw,paid_out_date) VALUES
  (@MX, 'BE2-S-MX-2026-09', '2026-09-01', 66680, '2026-09-22'),
  (@DX, 'BE2-S-DX-2026-09', '2026-09-01', 59500, '2026-09-22'),
  (@MX, 'BE2-S-MX-2026-10', '2026-10-01', 88060, '2026-10-20'),
  (@DX, 'BE2-S-DX-2026-10', '2026-10-01', 67900, '2026-10-20'),
  (@MX, 'BE2-S-MX-2026-11', '2026-11-01', 77870, '2026-11-20'),
  (@DX, 'BE2-S-DX-2026-11', '2026-11-01', 56400, '2026-11-20'),
  (@MX, 'BE2-S-MX-2026-12', '2026-12-01', 76960, '2026-12-21'),
  (@DX, 'BE2-S-DX-2026-12', '2026-12-01', 216600, '2026-12-21'),
  (@MX, 'BE2-S-MX-2027-01', '2027-01-01', 130610, '2027-01-20'),
  (@DX, 'BE2-S-DX-2027-01', '2027-01-01', 249000, '2027-01-20'),
  (@MX, 'BE2-S-MX-2027-02', '2027-02-01', 113840, '2027-02-20'),
  (@DX, 'BE2-S-DX-2027-02', '2027-02-01', 273000, '2027-02-20')
AS seeded ON DUPLICATE KEY UPDATE billed_total_krw=seeded.billed_total_krw, paid_out_date=seeded.paid_out_date;

SET @B_MX_06=(SELECT id FROM mock_card_statements WHERE card_id=@MX AND statement_key='BE2-S-MX-2026-09');
SET @B_DX_06=(SELECT id FROM mock_card_statements WHERE card_id=@DX AND statement_key='BE2-S-DX-2026-09');
SET @B_MX_07=(SELECT id FROM mock_card_statements WHERE card_id=@MX AND statement_key='BE2-S-MX-2026-10');
SET @B_DX_07=(SELECT id FROM mock_card_statements WHERE card_id=@DX AND statement_key='BE2-S-DX-2026-10');
SET @B_MX_08=(SELECT id FROM mock_card_statements WHERE card_id=@MX AND statement_key='BE2-S-MX-2026-11');
SET @B_DX_08=(SELECT id FROM mock_card_statements WHERE card_id=@DX AND statement_key='BE2-S-DX-2026-11');
SET @B_MX_09=(SELECT id FROM mock_card_statements WHERE card_id=@MX AND statement_key='BE2-S-MX-2026-12');
SET @B_DX_09=(SELECT id FROM mock_card_statements WHERE card_id=@DX AND statement_key='BE2-S-DX-2026-12');
SET @B_MX_10=(SELECT id FROM mock_card_statements WHERE card_id=@MX AND statement_key='BE2-S-MX-2027-01');
SET @B_DX_10=(SELECT id FROM mock_card_statements WHERE card_id=@DX AND statement_key='BE2-S-DX-2027-01');
SET @B_MX_11=(SELECT id FROM mock_card_statements WHERE card_id=@MX AND statement_key='BE2-S-MX-2027-02');
SET @B_DX_11=(SELECT id FROM mock_card_statements WHERE card_id=@DX AND statement_key='BE2-S-DX-2027-02');

INSERT INTO mock_card_statement_items (statement_id,item_key,merchant_name,used_on,currency_code,purchase_amount_krw,billed_amount_krw) VALUES
  (@B_MX_06, 'BE2-S-MX-2026-09-1', '성산동 그린마트', '2026-09-04', 'KRW', 44780, 44780),
  (@B_MX_06, 'BE2-S-MX-2026-09-2', '페이북 동네넛마켓', '2026-09-17', 'KRW', 21900, 21900),
  (@B_DX_06, 'BE2-S-DX-2026-09-1', '연남동 소담식당', '2026-09-07', 'KRW', 26800, 26800),
  (@B_DX_06, 'BE2-S-DX-2026-09-2', '후불교통비', '2026-09-10', 'KRW', 32700, 32700),
  (@B_MX_07, 'BE2-S-MX-2026-10-1', '카페 오후', '2026-10-03', 'KRW', 24800, 24800),
  (@B_MX_07, 'BE2-S-MX-2026-10-2', '홈플러스 합정점', '2026-10-08', 'KRW', 47360, 47360),
  (@B_MX_07, 'BE2-S-MX-2026-10-3', '네이버페이 리틀포레', '2026-10-18', 'KRW', 15900, 15900),
  (@B_DX_07, 'BE2-S-DX-2026-10-1', '후불교통비', '2026-10-10', 'KRW', 28400, 28400),
  (@B_DX_07, 'BE2-S-DX-2026-10-2', '망원시장', '2026-10-16', 'KRW', 39500, 39500),
  (@B_MX_08, 'BE2-S-MX-2026-11-1', '망원 월드마트', '2026-11-06', 'KRW', 63270, 63270),
  (@B_MX_08, 'BE2-S-MX-2026-11-2', '햇살약국', '2026-11-18', 'KRW', 14600, 14600),
  (@B_DX_08, 'BE2-S-DX-2026-11-1', '서교동 온기국수', '2026-11-08', 'KRW', 19500, 19500),
  (@B_DX_08, 'BE2-S-DX-2026-11-2', '후불교통비', '2026-11-10', 'KRW', 36900, 36900),
  (@B_MX_09, 'BE2-S-MX-2026-12-1', '마포 하나로마트', '2026-12-04', 'KRW', 58460, 58460),
  (@B_MX_09, 'BE2-S-MX-2026-12-2', '동네책방 별책', '2026-12-17', 'KRW', 18500, 18500),
  (@B_DX_09, 'BE2-S-DX-2026-12-1', '상암동 들풀한식', '2026-12-06', 'KRW', 34800, 34800),
  (@B_DX_09, 'BE2-S-DX-2026-12-2', '후불교통비', '2026-12-10', 'KRW', 31800, 31800),
  (@B_MX_10, 'BE2-S-MX-2027-01-1', '이마트 마포점', '2027-01-03', 'KRW', 66910, 66910),
  (@B_MX_10, 'BE2-S-MX-2027-01-2', '카카오페이 키즈앤북', '2027-01-17', 'KRW', 23800, 23800),
  (@B_DX_10, 'BE2-S-DX-2027-01-1', '합정역 모락식당', '2027-01-07', 'KRW', 42300, 42300),
  (@B_DX_10, 'BE2-S-DX-2027-01-2', '후불교통비', '2027-01-10', 'KRW', 26700, 26700),
  (@B_MX_11, 'BE2-S-MX-2027-02-1', '연희동 푸른마트', '2027-02-05', 'KRW', 53740, 53740),
  (@B_MX_11, 'BE2-S-MX-2027-02-2', '어린이 과학관 매점', '2027-02-18', 'KRW', 17200, 17200),
  (@B_DX_11, 'BE2-S-DX-2027-02-1', '성산동 작은식탁', '2027-02-08', 'KRW', 38600, 38600),
  (@B_DX_11, 'BE2-S-DX-2027-02-2', '후불교통비', '2027-02-10', 'KRW', 34400, 34400),
  (@B_DX_09, 'BE2-S-DX-2026-12-ELECTRIC', '한국전력 전기요금', '2026-12-03', 'KRW', 150000, 150000),
  (@B_DX_10, 'BE2-S-DX-2027-01-ELECTRIC', '한국전력 전기요금', '2027-01-02', 'KRW', 180000, 180000),
  (@B_MX_10, 'BE2-S-MX-2027-01-RECURRING', '온새미홈', '2027-01-05', 'KRW', 39900, 39900),
  (@B_DX_11, 'BE2-S-DX-2027-02-ELECTRIC', '한국전력 전기요금', '2027-02-03', 'KRW', 200000, 200000),
  (@B_MX_11, 'BE2-S-MX-2027-02-RECURRING', '온새미홈', '2027-02-05', 'KRW', 42900, 42900)
ON DUPLICATE KEY UPDATE id=mock_card_statement_items.id;

INSERT INTO mock_month_coverage (subject_id,institution_id,resource_type,resource_key,month_start,coverage_status) VALUES
  (@mom, @DEMO_WOORI_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MA', '2026-09-01', 'AVAILABLE'),
  (@mom, @DEMO_SHINHAN_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MB', '2026-09-01', 'AVAILABLE'),
  (@mom, @DEMO_KB_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MC', '2026-09-01', 'AVAILABLE'),
  (@mom, @DEMO_IBK_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MD', '2026-09-01', 'AVAILABLE'),
  (@dad, @DEMO_WOORI_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DA', '2026-09-01', 'AVAILABLE'),
  (@dad, @DEMO_SHINHAN_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DB', '2026-09-01', 'AVAILABLE'),
  (@dad, @DEMO_KB_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DC', '2026-09-01', 'AVAILABLE'),
  (@mom, @DEMO_WOORI_CARD, 'CARD_STATEMENTS', 'DEMO26S-MX', '2026-09-01', 'AVAILABLE'),
  (@dad, @DEMO_SHINHAN_CARD, 'CARD_STATEMENTS', 'DEMO26S-DX', '2026-09-01', 'AVAILABLE'),
  (@mom, @DEMO_WOORI_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MA', '2026-10-01', 'AVAILABLE'),
  (@mom, @DEMO_SHINHAN_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MB', '2026-10-01', 'AVAILABLE'),
  (@mom, @DEMO_KB_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MC', '2026-10-01', 'AVAILABLE'),
  (@mom, @DEMO_IBK_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MD', '2026-10-01', 'AVAILABLE'),
  (@dad, @DEMO_WOORI_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DA', '2026-10-01', 'AVAILABLE'),
  (@dad, @DEMO_SHINHAN_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DB', '2026-10-01', 'AVAILABLE'),
  (@dad, @DEMO_KB_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DC', '2026-10-01', 'AVAILABLE'),
  (@mom, @DEMO_WOORI_CARD, 'CARD_STATEMENTS', 'DEMO26S-MX', '2026-10-01', 'AVAILABLE'),
  (@dad, @DEMO_SHINHAN_CARD, 'CARD_STATEMENTS', 'DEMO26S-DX', '2026-10-01', 'AVAILABLE'),
  (@mom, @DEMO_WOORI_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MA', '2026-11-01', 'AVAILABLE'),
  (@mom, @DEMO_SHINHAN_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MB', '2026-11-01', 'AVAILABLE'),
  (@mom, @DEMO_KB_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MC', '2026-11-01', 'AVAILABLE'),
  (@mom, @DEMO_IBK_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MD', '2026-11-01', 'AVAILABLE'),
  (@dad, @DEMO_WOORI_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DA', '2026-11-01', 'AVAILABLE'),
  (@dad, @DEMO_SHINHAN_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DB', '2026-11-01', 'AVAILABLE'),
  (@dad, @DEMO_KB_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DC', '2026-11-01', 'AVAILABLE'),
  (@mom, @DEMO_WOORI_CARD, 'CARD_STATEMENTS', 'DEMO26S-MX', '2026-11-01', 'AVAILABLE'),
  (@dad, @DEMO_SHINHAN_CARD, 'CARD_STATEMENTS', 'DEMO26S-DX', '2026-11-01', 'AVAILABLE'),
  (@mom, @DEMO_WOORI_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MA', '2026-12-01', 'AVAILABLE'),
  (@mom, @DEMO_SHINHAN_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MB', '2026-12-01', 'AVAILABLE'),
  (@mom, @DEMO_KB_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MC', '2026-12-01', 'AVAILABLE'),
  (@mom, @DEMO_IBK_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MD', '2026-12-01', 'AVAILABLE'),
  (@dad, @DEMO_WOORI_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DA', '2026-12-01', 'AVAILABLE'),
  (@dad, @DEMO_SHINHAN_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DB', '2026-12-01', 'AVAILABLE'),
  (@dad, @DEMO_KB_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DC', '2026-12-01', 'AVAILABLE'),
  (@mom, @DEMO_WOORI_CARD, 'CARD_STATEMENTS', 'DEMO26S-MX', '2026-12-01', 'AVAILABLE'),
  (@dad, @DEMO_SHINHAN_CARD, 'CARD_STATEMENTS', 'DEMO26S-DX', '2026-12-01', 'AVAILABLE'),
  (@mom, @DEMO_WOORI_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MA', '2027-01-01', 'AVAILABLE'),
  (@mom, @DEMO_SHINHAN_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MB', '2027-01-01', 'AVAILABLE'),
  (@mom, @DEMO_KB_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MC', '2027-01-01', 'AVAILABLE'),
  (@mom, @DEMO_IBK_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MD', '2027-01-01', 'AVAILABLE'),
  (@dad, @DEMO_WOORI_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DA', '2027-01-01', 'AVAILABLE'),
  (@dad, @DEMO_SHINHAN_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DB', '2027-01-01', 'AVAILABLE'),
  (@dad, @DEMO_KB_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DC', '2027-01-01', 'AVAILABLE'),
  (@mom, @DEMO_WOORI_CARD, 'CARD_STATEMENTS', 'DEMO26S-MX', '2027-01-01', 'AVAILABLE'),
  (@dad, @DEMO_SHINHAN_CARD, 'CARD_STATEMENTS', 'DEMO26S-DX', '2027-01-01', 'AVAILABLE'),
  (@mom, @DEMO_WOORI_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MA', '2027-02-01', 'AVAILABLE'),
  (@mom, @DEMO_SHINHAN_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MB', '2027-02-01', 'AVAILABLE'),
  (@mom, @DEMO_KB_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MC', '2027-02-01', 'AVAILABLE'),
  (@mom, @DEMO_IBK_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-MD', '2027-02-01', 'AVAILABLE'),
  (@dad, @DEMO_WOORI_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DA', '2027-02-01', 'AVAILABLE'),
  (@dad, @DEMO_SHINHAN_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DB', '2027-02-01', 'AVAILABLE'),
  (@dad, @DEMO_KB_BANK, 'BANK_TRANSACTIONS', 'DEMO26S-DC', '2027-02-01', 'AVAILABLE'),
  (@mom, @DEMO_WOORI_CARD, 'CARD_STATEMENTS', 'DEMO26S-MX', '2027-02-01', 'AVAILABLE'),
  (@dad, @DEMO_SHINHAN_CARD, 'CARD_STATEMENTS', 'DEMO26S-DX', '2027-02-01', 'AVAILABLE')
ON DUPLICATE KEY UPDATE id=mock_month_coverage.id;

COMMIT;
