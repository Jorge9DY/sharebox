// Run with: node --test tests/frontend/score.test.mjs
import assert from 'node:assert/strict';
import { test } from 'node:test';

import { percentOf, postStars, standing } from '../../frontend/score.js';

const entry = (position, id, totalScore) => ({ position, user: { id, username: `user${id}` }, totalScore });

test('the gap is one star more than the difference, because a tie does not overtake', () => {
  const result = standing([entry(1, 10, 21), entry(2, 20, 12)], 20);
  assert.equal(result.gap, 10);
  assert.equal(result.rival.user.id, 10);
  assert.equal(result.phase, 'chasing');
});

test('a tied player still needs one star', () => {
  const result = standing([entry(1, 10, 14), entry(2, 20, 14)], 20);
  assert.equal(result.gap, 1);
  assert.equal(result.phase, 'close');
});

test('the phase changes to close exactly at the threshold', () => {
  assert.equal(standing([entry(1, 10, 15), entry(2, 20, 10)], 20).phase, 'close'); // 6 stars left
  assert.equal(standing([entry(1, 10, 16), entry(2, 20, 10)], 20).phase, 'chasing'); // 7 stars left
});

test('the leader sees the advantage over the second player', () => {
  const result = standing([entry(1, 10, 21), entry(2, 20, 14)], 10);
  assert.equal(result.phase, 'leader');
  assert.equal(result.gap, 7);
});

test('a player alone in the group leads without a rival', () => {
  const result = standing([entry(1, 10, 0)], 10);
  assert.equal(result.phase, 'leader');
  assert.equal(result.rival, null);
  assert.equal(result.gap, null);
});

test('someone who is not in the ranking has no standing', () => {
  assert.equal(standing([entry(1, 10, 5)], 99), null);
  assert.equal(standing([], 99), null);
});

test('bars do not divide by zero when nobody has stars', () => {
  assert.equal(percentOf(0, 0), 0);
  assert.equal(percentOf(7, 21), 33);
});

test('the stars of a post are recovered from the average', () => {
  assert.equal(postStars({ avgRating: 14 / 3, ratingCount: 3 }), 14);
  assert.equal(postStars({ avgRating: 0, ratingCount: 0 }), 0);
});
