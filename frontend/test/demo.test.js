import { test } from 'node:test';
import assert from 'node:assert/strict';
import { DEMO_MOVE_LIMIT, isDemo, planMoveLimit } from '../src/lib/demo.js';

test('the demo data plan with the moves of "schnell" while the rules keep the default thoroughness', () => {
  const demo = { source: 'synthetic' };
  assert.equal(isDemo(demo), true);
  assert.equal(planMoveLimit('', demo, null), DEMO_MOVE_LIMIT);
  assert.equal(planMoveLimit('', demo, {}), DEMO_MOVE_LIMIT);
  assert.equal(planMoveLimit('', demo, { thoroughness: 'NORMAL' }), DEMO_MOVE_LIMIT);
  assert.equal(planMoveLimit('', demo, { thoroughness: 'THOROUGH' }), '');
  assert.equal(planMoveLimit('', demo, { thoroughness: 'FAST' }), '');
  assert.equal(planMoveLimit('5000', demo, null), '5000');
});

test('other data leave the moves to the server', () => {
  for (const dataset of [{ source: 'import' }, { source: 'anonymisiert' }, { source: null }, null]) {
    assert.equal(isDemo(dataset), false);
    assert.equal(planMoveLimit('', dataset, null), '');
  }
  assert.equal(planMoveLimit('7000', { source: 'import' }, null), '7000');
});
