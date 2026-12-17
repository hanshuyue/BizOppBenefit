// Local, in-memory fault-injection server for manual browser regression only.
import http from 'node:http'
let rows = []
let failNextList = false
let follows = []
let postCount = 0
let followPostCount = 0
let failSolutionList = false
let failSolutionDetail = false
let reviewPostCount = 0
const solutionRow = {id: 1, code: 'REVIEW-TEST', name: '评价测试方案', keywords: '', category: '项目', industry: '教育', owner: 'admin', version: 0, views: 0, downloads: 0, created_at: '2026-11-06T12:00:00Z', rating: null, rating_count: 0}
const slowSolution = {...solutionRow, id:2, code:'SLOW-DETAIL', name:'慢响应测试方案'}
const reply = (res, status, data) => { res.writeHead(status, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(data)) }
http.createServer((req, res) => {
  let body = ''
  req.on('data', chunk => body += chunk)
  req.on('end', () => {
    const path = new URL(req.url, 'http://localhost').pathname
    if (req.method === 'POST' && path === '/api/auth/login') return reply(res, 200, { token:'test-token' })
    if (path === '/api/auth/me') return reply(res, 200, { username:'admin', role:'ADMIN', industries:[], avatar:'' })
    if (path === '/api/users') return reply(res, 200, [])
    if (path === '/api/solutions' && req.method === 'GET') { if (failSolutionList) { failSolutionList=false; return reply(res, 503, {}) } return reply(res, 200, [slowSolution, solutionRow]) }
    if (path === '/api/solutions/2' && req.method === 'GET') return setTimeout(() => reply(res, 200, {...slowSolution, reviews:[]}), 8000)
    if (path === '/api/solutions/1' && req.method === 'GET') { if(failSolutionDetail){ failSolutionDetail=false; return reply(res, 503, {}) } return reply(res, 200, {...solutionRow, reviews:[]}) }
    if (path === '/api/solutions/1/reviews' && req.method === 'POST') { reviewPostCount++; failSolutionDetail=true; return setTimeout(() => reply(res, 200, {}), 2000) }
    if (path === '/api/solutions' && req.method === 'POST') { failSolutionList=true; return reply(res, 200, { id:1, code:'TEST', name:'test' }) }
    if (path === '/test/stats') return reply(res, 200, { postCount, followPostCount, reviewPostCount, rows: rows.length, follows: follows.length })
    if (req.method === 'GET' && path === '/api/opportunities') {
      if (failNextList) { failNextList = false; return reply(res, 503, { message:'simulated list failure' }) }
      return reply(res, 200, rows)
    }
    if (req.method === 'POST' && path === '/api/opportunities') {
      postCount++
      const data = JSON.parse(body)
      if (data.code === 'LOST') return req.socket.destroy()
      const row = { ...data, id: rows.length + 1, version:0, business_status:'跟进', owner:'admin' }
      rows.unshift(row)
      failNextList = data.code === 'FAULT'
      if (data.code === 'SLOW') return setTimeout(() => reply(res, 200, row), 10000)
      return reply(res, 200, row)
    }
    if (/^\/api\/opportunities\/\d+\/history$/.test(path)) { const id=Number(path.split('/')[3]); const data=[{actor:`test-${id}`,details:'创建商机',created_at:'2026-11-06T12:00:00Z'}]; return id===1 ? setTimeout(() => reply(res, 200, data), 10000) : reply(res, 200, data) }
    if (/^\/api\/opportunities\/\d+\/follow-ups$/.test(path)) {
      const opportunityId=Number(path.split('/')[3])
      if (req.method === 'POST') { followPostCount++; const data = JSON.parse(body); if(data.content==='LOST') return req.socket.destroy(); follows.unshift({ id:followPostCount, opportunityId, actor:'admin', content:data.content, next_plan:data.nextPlan, created_at:'2026-11-06T12:00:00Z' }); return setTimeout(() => reply(res, 200, {}), 2000) }
      return reply(res, 200, follows.filter(item => item.opportunityId === opportunityId))
    }
    return reply(res, 404, {})
  })
}).listen(18082, '127.0.0.1', () => console.log('Fault injection server ready on 18082'))
