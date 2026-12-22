import { test } from 'node:test';
import assert from 'node:assert/strict';
import { t } from '../src/lib/texts.js';
import { areasWithoutDemand, chipCount, closeChecklist, defaultSolveMode, hasDuties, finishedMessage, openDuties, planHeadline, planStatusWord, problemConstraints, stopReasonText, qualityDeductions, qualityShares, scoreWords } from '../src/lib/plan-status.js';

test('headline: one verdict with one number, rule violations first', () => {
  assert.deepEqual(planHeadline({ hard: 0, open: 0, uncoveredHours: 0 }), { level: 'good', text: 'Plan verwendbar' });
  assert.deepEqual(planHeadline({ hard: 0, open: 3, uncoveredHours: 16 }), { level: 'warn', text: '3 Dienste offen (16 Stunden unbesetzt)' });
  assert.deepEqual(planHeadline({ hard: 0, open: 1, uncoveredHours: 7.5 }), { level: 'warn', text: '1 Dienst offen (7,5 Stunden unbesetzt)' });
  // while solving: the running time and how long ago the last better plan was found
  assert.equal(planHeadline({ solving: true, seconds: 90, improvedSeconds: 85 }).text, 'Planung läuft (90 s), zuletzt besser vor 5 s');
  assert.equal(planHeadline({ solving: true, seconds: 3 }).text, 'Planung läuft (3 s)');
  assert.deepEqual(planHeadline({ hard: 2, open: 0, uncoveredHours: 0 }), { level: 'bad', text: '2 Regelverstöße' });
  assert.deepEqual(planHeadline({ hard: 1, open: 1, uncoveredHours: 7.5 }), { level: 'bad', text: '1 Regelverstoß' });
});

test('headline: never "usable" without a plan, while solving or without an analysis', () => {
  assert.equal(planHeadline({ planned: false, open: null }).level, 'none');
  assert.equal(planHeadline({ open: null }).level, 'none');
  assert.deepEqual(planHeadline({ solving: true, seconds: 12, hard: 3, uncoveredHours: 4 }), { level: 'solving', text: 'Planung läuft (12 s)' });
  assert.deepEqual(planHeadline({ open: null, uncoveredHours: 2 }), { level: 'warn', text: '2 Stunden unbesetzt' });
  // the state gives no current count (null) and there is no analysis: the violations are unknown, not 0
  assert.deepEqual(planHeadline({ hard: null, open: null, uncoveredHours: 2 }), { level: 'none', text: 'Plan noch nicht ausgewertet' });
});

test('open duties: one per missing person and stretch of at most the longest shift', () => {
  const shifts = [{ areaId: 'AN', start: '07:00', end: '19:00' }, { areaId: 'AN', start: '19:00', end: '07:00' },
    { areaId: 'DR', start: '06:00', end: '14:00' }];
  const gap = (areaId, from, to, required, planned) => ({ areaId, from: `2027-01-${from}:00`, to: `2027-01-${to}:00`, required, planned });
  // one duty taken out: its time falls into gaps with different demand, still one duty
  assert.equal(openDuties([gap('AN', '05T07:00', '05T09:00', 3, 2), gap('AN', '05T09:00', '05T17:00', 4, 3), gap('AN', '05T17:00', '05T19:00', 3, 2)], shifts), 1);
  // two people missing at once
  assert.equal(openDuties([gap('AN', '05T07:00', '05T19:00', 3, 1)], shifts), 2);
  // a day and the night after it: two stretches of the longest shift
  assert.equal(openDuties([gap('AN', '05T07:00', '06T07:00', 2, 1)], shifts), 2);
  // gaps with a break between them, and other areas, count on their own; 8-hour shifts cut a 16-hour gap in two
  assert.equal(openDuties([gap('AN', '05T07:00', '05T09:00', 1, 0), gap('AN', '05T10:00', '05T12:00', 1, 0),
    gap('DR', '05T06:00', '05T22:00', 1, 0)], shifts), 4);
  assert.equal(openDuties([], shifts), 0);
});

test('Planen suggests filling gaps only once the plan is out or the month has begun', () => {
  assert.equal(defaultSolveMode({ issued: null, month: '2027-01', today: '2026-12-20' }), 'improve');
  assert.equal(defaultSolveMode({ issued: '2026-12-18T10:00:00Z', month: '2027-01', today: '2026-12-20' }), 'gaps');
  assert.equal(defaultSolveMode({ issued: null, month: '2027-01', today: '2027-01-01' }), 'gaps');
  assert.equal(defaultSolveMode({ issued: null, month: '2027-01', today: '2027-02-03' }), 'gaps');
});

test('chips: violated hard rules, then soft rules with a high share of the soft penalty', () => {
  const c = (id, level, score, matches) => ({ id, level, score, matches });
  const list = problemConstraints([
    c('dailyRest', 'HARD', -2, 2), c('qualification', 'HARD', 0, 0), c('absence', 'HARD', -5, 5),
    c('demand', 'MEDIUM', -9000, 4),
    c('wishes', 'SOFT', -500, 5), c('blockLength', 'SOFT', -300, 30), c('fairNights', 'SOFT', -150, 3),
    c('forwardRotation', 'SOFT', -50, 50), c('shiftVariety', 'SOFT', 0, 0),
  ]);
  // soft total -1000: fairNights 15 % and up are in, forwardRotation (5 %) is not
  assert.deepEqual(list.map((x) => x.id), ['absence', 'dailyRest', 'wishes', 'blockLength', 'fairNights']);
  assert.deepEqual(problemConstraints(undefined), []);
  // a fairness rule is one comparison of everybody: no count
  assert.equal(chipCount(c('fairNights', 'SOFT', -150, 1)), null);
  assert.equal(chipCount(c('wishes', 'SOFT', -500, 5)), 5);
});

test('close checklist: violations, gaps, plan out of date; no analysis counts as open', () => {
  const ok = closeChecklist({ hardViolations: 0 }, { hardViolations: 0, gaps: [], uncoveredHours: 0 });
  assert.deepEqual(ok.map((i) => i.ok), [true, true, true]);
  assert.deepEqual(ok.map((i) => i.text), ['Keine Regelverstöße', 'Keine offenen Lücken', 'Plan aktuell']);
  const gaps = ['05', '07', '09'].map((d) => ({ areaId: 'AN', from: `2027-01-${d}T07:00:00`, to: `2027-01-${d}T19:00:00`, required: 1, planned: 0 }));
  const open = closeChecklist({ hardViolations: 0, stale: true }, { hardViolations: 2, gaps, uncoveredHours: 36 }, [{ areaId: 'AN', start: '07:00', end: '19:00' }]);
  assert.deepEqual(open.map((i) => i.ok), [false, false, false]);
  assert.deepEqual(open.map((i) => i.text), ['2 Regelverstöße', '3 Dienste offen (36 Stunden unbesetzt)', 'Plan veraltet: neu planen']);
  assert.deepEqual(closeChecklist({ hardViolations: 0, previousMonthChanged: true }, null).map((i) => i.ok), [true, false, false]);
  // a stored count that may be out of date comes as null: without an analysis the violations are not known
  const unknown = closeChecklist({ hardViolations: null, stale: true }, null);
  assert.deepEqual(unknown.map((i) => i.ok), [false, false, false]);
  assert.equal(unknown[0].text, 'Regelverstöße nicht geprüft: keine Auswertung verfügbar');
});

test('score in words: violations counted, staff in person hours, the quality deductions without sign', () => {
  assert.equal(scoreWords({ score: '0hard/-5430medium/-6185375soft', hard: 0, uncovered: 0, overstaffed: 90.5 }),
    `Regelverstöße 0, fehlende Besetzung 0 Personenstunden, Überbesetzung 90,5 Personenstunden, Qualität: Abzüge ${(6185375).toLocaleString('de-AT')}`);
  assert.equal(scoreWords({ score: '-120hard/-2000000060medium/-5soft', hard: 2, uncovered: 2 / 60, overstaffed: 1 }),
    'Regelverstöße 2, fehlende Besetzung 0 Personenstunden, Überbesetzung 1 Personenstunden, Qualität: Abzüge 5');
  assert.equal(scoreWords({ score: null }), '–');
});

test('quality: the rules with the largest share of the deductions instead of a number in the millions', () => {
  const constraints = [{ id: 'blocks', level: 'SOFT', score: -500 }, { id: 'nights', level: 'SOFT', score: -300 },
    { id: 'weekends', level: 'SOFT', score: -150 }, { id: 'single', level: 'SOFT', score: -50 }, { id: 'fair', level: 'SOFT', score: 0 },
    { id: 'demand', level: 'MEDIUM', score: -9000 }, { id: 'rest', level: 'HARD', score: -1 }];
  const shares = qualityShares(constraints);
  assert.deepEqual(shares.map((s) => [s.c.id, s.share]), [['blocks', 50], ['nights', 30], ['weekends', 15]]);
  const labels = { blocks: 'Dienstblöcke', nights: 'Nächte', weekends: 'Wochenenden' };
  assert.equal(scoreWords({ score: '0hard/0medium/-1000soft', shares, label: (c) => labels[c.id] }),
    'Regelverstöße 0, fehlende Besetzung 0 Personenstunden, Überbesetzung 0 Personenstunden, Qualität: Abzüge vor allem durch Dienstblöcke 50 %, Nächte 30 %, Wochenenden 15 %');
  assert.equal(qualityDeductions('0hard/0medium/-6689009soft'), 6689009);
  assert.equal(qualityDeductions(null), null);
  assert.deepEqual(qualityShares([]), []);
  // a share under half a percent is left out
  assert.deepEqual(qualityShares([{ id: 'a', level: 'SOFT', score: -999 }, { id: 'b', level: 'SOFT', score: -1 }]).map((s) => s.c.id), ['a']);
});

test('headline: never green for an empty plan or where no area asks for anyone', () => {
  // no minimum demand in any area: nobody was planned
  assert.deepEqual(planHeadline({ hard: 0, open: 0, uncoveredHours: 0, duties: 0, areas: 4, areasWithoutDemand: 4 }),
    { level: 'warn', text: 'Kein Bereich hat Bedarf: niemand eingeteilt' });
  // some areas without demand: named, not green
  assert.deepEqual(planHeadline({ hard: 0, open: 0, uncoveredHours: 0, duties: 120, areas: 4, areasWithoutDemand: 1 }),
    { level: 'warn', text: '1 Bereich ohne Bedarf: dort niemand eingeteilt' });
  assert.equal(planHeadline({ hard: 0, open: 0, duties: 0, areas: 4, areasWithoutDemand: 0 }).level, 'warn');
  // normal: green
  assert.equal(planHeadline({ hard: 0, open: 0, uncoveredHours: 0, duties: 120, areas: 4, areasWithoutDemand: 0 }).level, 'good');
  assert.equal(areasWithoutDemand({ areas: [{ id: 'A' }, { id: 'B' }], demand: [{ areaId: 'A', min: 1 }, { areaId: 'B', min: 0 }] }), 1);
});

test('a quality rule of no person gets no chip, whose list shows people', () => {
  const list = problemConstraints([{ id: 'overMinimum', level: 'SOFT', score: -900000, matches: 30 },
    { id: 'blockLength', level: 'SOFT', score: -100000, matches: 5 }]);
  assert.deepEqual(list.map((c) => c.id), ['blockLength']);
});

test('a strict order hides no other quality rule, neither its chip nor its share', () => {
  const others = [{ id: 'blockLength', level: 'SOFT', score: -300000, matches: 8 }, { id: 'wishes', level: 'SOFT', score: -100000, matches: 5 }];
  const all = [...others, { id: 'areaPriorityFirst', level: 'SOFT', score: -900000000, matches: 60 }];
  assert.deepEqual(problemConstraints(all).map((c) => c.id), ['blockLength', 'wishes']);
  assert.deepEqual(qualityShares(all).map((s) => [s.c.id, s.share]), [['blockLength', 75], ['wishes', 25]]);
});

test('the message at the end of a planning says when the time limit ended it before its moves', () => {
  assert.equal(finishedMessage({ timeLimitReached: false }), 'Planung beendet');
  assert.equal(finishedMessage({}), 'Planung beendet');
  assert.equal(finishedMessage({ timeLimitReached: true }), 'Planung beendet: Zeitgrenze erreicht, Plan hängt vom Rechner ab');
});

test('Planen asks how to plan only for duties of people in the data', () => {
  const people = [{ id: 'E1' }, { id: 'E2' }];
  assert.equal(hasDuties([{ personId: 'E1', shiftId: null }, { personId: 'P0001', shiftId: 'A1' }], people), false);
  assert.equal(hasDuties([{ personId: 'E2', shiftId: 'F' }, { personId: 'P0001', shiftId: 'A1' }], people), true);
  assert.equal(hasDuties([], people), false);
});

test('status word: an aborted run shows as "Entwurf (abgebrochen)" until the month is planned again', () => {
  assert.equal(planStatusWord('STOPPED'), 'Entwurf (abgebrochen)');
  // planned again to the end, or still running: a plain draft
  assert.equal(planStatusWord('SOLVED'), 'Entwurf');
  assert.equal(planStatusWord('SOLVING'), 'Entwurf');
  assert.equal(planStatusWord('FAILED'), 'Entwurf');
  assert.equal(planStatusWord('CLOSED'), 'abgeschlossen');
  // the same word as on the Monate page
  assert.equal(planStatusWord('STOPPED'), t('months.plan.STOPPED'));
});

test('the reason of a stopped plan stands next to its status word; without one it shows as before', () => {
  assert.equal(stopReasonText({ status: 'STOPPED', stopReason: 'STOP' }), 'mit „Stopp“ beendet');
  assert.equal(stopReasonText({ status: 'STOPPED', stopReason: 'RESTART' }), 'durch einen Neustart abgebrochen');
  assert.equal(stopReasonText({ status: 'STOPPED', stopReason: 'REOPEN' }), 'Monat wieder geöffnet');
  assert.equal(stopReasonText({ status: 'STOPPED', stopReason: 'PLAN_IMPORT' }), 'Plan eingespielt');
  assert.equal(stopReasonText({ status: 'STOPPED', stopReason: 'BY_HAND' }), 'von Hand begonnen');
  // a plan stored before the reason was kept, an unknown reason, another status
  assert.equal(stopReasonText({ status: 'STOPPED' }), null);
  assert.equal(stopReasonText({ status: 'STOPPED', stopReason: 'LATER' }), null);
  assert.equal(stopReasonText({ status: 'SOLVED', stopReason: 'STOP' }), null);
  assert.equal(stopReasonText(), null);
});
