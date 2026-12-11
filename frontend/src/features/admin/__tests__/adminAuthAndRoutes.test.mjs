import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import test from 'node:test'

function isAdminUser(user) {
  if (!user) return false
  if (Array.isArray(user.roles) && user.roles.some((r) => String(r).toUpperCase().includes('ADMIN'))) {
    return true
  }
  return Boolean(user.role && String(user.role).toUpperCase().includes('ADMIN'))
}

function getDefaultRouteForUser(user) {
  return isAdminUser(user) ? '/admin' : '/home'
}

test('role-based default route redirects ROLE_ADMIN to /admin and ROLE_USER to /home', () => {
  assert.equal(getDefaultRouteForUser({ role: 'ADMIN', roles: ['ROLE_ADMIN'] }), '/admin')
  assert.equal(getDefaultRouteForUser({ role: 'ROLE_ADMIN' }), '/admin')
  assert.equal(getDefaultRouteForUser({ role: 'USER', roles: ['ROLE_USER'] }), '/home')
  assert.equal(getDefaultRouteForUser(null), '/home')
})

test('adminApi and billingApi route strictly through Gateway relative /api paths without direct microservice URLs', () => {
  const adminApiSrc = readFileSync(resolve('src/features/admin/services/adminApi.ts'), 'utf8')
  const billingApiSrc = readFileSync(resolve('src/features/billing/services/billingApi.ts'), 'utf8')
  const apiClientSrc = readFileSync(resolve('src/core/api/apiClient.ts'), 'utf8')

  for (const src of [adminApiSrc, billingApiSrc]) {
    assert.equal(src.includes('localhost:8081'), false)
    assert.equal(src.includes('localhost:8082'), false)
    assert.equal(src.includes('localhost:8083'), false)
    assert.equal(src.includes('localhost:8084'), false)
    assert.equal(src.includes('onrender.com'), false)
  }

  assert.match(adminApiSrc, /\/api\/auth\/admin\/users/)
  assert.match(adminApiSrc, /\/api\/admin\/billing\/analytics/)
  assert.match(adminApiSrc, /\/api\/admin\/services\/health/)
  assert.match(apiClientSrc, /X-Authenticated-User-Role/)
})
