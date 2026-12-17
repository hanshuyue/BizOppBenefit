// 所有金额以十进制字符串（分）累加，避免浮点相加误差。
export function amountFen(value){
  if(value===null || value===undefined || value==='') return null
  const text=typeof value==='number' && Number.isFinite(value) ? value.toFixed(2) : String(value).trim()
  const m=/^(\d+)(?:\.(\d{1,2}))?$/.exec(text)
  return m ? (m[1]+(m[2]||'').padEnd(2,'0')).replace(/^0+(?=\d)/,'') : null
}
export function addDigits(a,b){let i=a.length-1,j=b.length-1,carry=0,out='';while(i>=0||j>=0||carry){const n=(i>=0?Number(a[i--]):0)+(j>=0?Number(b[j--]):0)+carry;out=String(n%10)+out;carry=Math.floor(n/10)}return out.replace(/^0+(?=\d)/,'')}
export function formatWan(fen){const s=fen.padStart(7,'0'),whole=s.slice(0,-6).replace(/^0+(?=\d)/,''),fraction=s.slice(-6).replace(/0+$/,'');return whole+(fraction?'.'+fraction:'')}
export function statistics(rows,key){const map=new Map();for(const row of rows){const name=String(row[key]||'').trim()|| (key==='district'?'未填写区县':key==='industry'?'未填写行业':'未分类');let g=map.get(name);if(!g){g={name,total:0,follow:0,paused:0,signed:0,terminated:0,amount:'0',missing:0};map.set(name,g)}g.total++;const status={'跟进':'follow','暂停':'paused','签约':'signed','终止':'terminated'}[row.business_status];if(status)g[status]++;if(status!=='terminated'){const amount=amountFen(row.amount);if(amount===null)g.missing++;else g.amount=addDigits(g.amount,amount)}}return [...map.values()].sort((a,b)=>b.total-a.total||a.name.localeCompare(b.name,'zh-CN'))}
