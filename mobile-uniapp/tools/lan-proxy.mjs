import http from 'node:http'
import os from 'node:os'
const address=process.argv[2], port=8082
const local=Object.values(os.networkInterfaces()).flat().some(i=>i && i.family==='IPv4' && !i.internal && i.address===address)
if(!local || !/^(192\.168\.|10\.|172\.(1[6-9]|2\d|3[01])\.)/.test(address||'')) { console.error('请指定本机内网 IPv4 地址，例如 node tools/lan-proxy.mjs 192.0.2.2'); process.exit(1) }
http.createServer((req,res)=>{
  if (!/^\/api(?:\/|\?|$)/.test(req.url || '')) {res.writeHead(404);res.end();return}
  const upstream=http.request({hostname:'127.0.0.1',port:8081,path:req.url,method:req.method,headers:{...req.headers,host:'127.0.0.1:8081'}},response=>{res.writeHead(response.statusCode,response.headers);response.pipe(res)})
  upstream.on('error',()=>{if(!res.headersSent)res.writeHead(502,{'content-type':'text/plain; charset=utf-8'});res.end('本机后端不可用')})
  req.on('aborted',()=>upstream.destroy());req.pipe(upstream)
}).listen(port,address,()=>console.log(`仅供受信任局域网临时调试：http://${address}:${port}/api；数据未加密，Ctrl+C 停止`))
