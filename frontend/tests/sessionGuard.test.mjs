import { test } from 'node:test'
import assert from 'node:assert/strict'
import { isCurrentSessionUnauthorized } from '../src/utils/sessionGuard.mjs'

test('only a 401 from the current authenticated session clears it', () => {
  assert.equal(isCurrentSessionUnauthorized(401, '/opportunities', 'Bearer new', 'new'), true)
  assert.equal(isCurrentSessionUnauthorized(401, '/opportunities/changes', 'Bearer old', 'new'), false)
  assert.equal(isCurrentSessionUnauthorized(401, '/opportunities', undefined, 'new'), false)
  assert.equal(isCurrentSessionUnauthorized(401, '/auth/login', 'Bearer new', 'new'), false)
  assert.equal(isCurrentSessionUnauthorized(503, '/opportunities', 'Bearer new', 'new'), false)
  assert.equal(isCurrentSessionUnauthorized(401, '/opportunities', 'Bearer old', null), false)
})
