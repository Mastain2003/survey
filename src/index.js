const J=(d,s=200)=>Response.json(d,{status:s});
const hex=b=>[...new Uint8Array(b)].map(x=>x.toString(16).padStart(2,'0')).join('');
const sha=async t=>hex(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(t)));
// 10000 rounds keeps within the free plan CPU limit; raise on a paid plan
async function pw(p,salt){const k=await crypto.subtle.importKey('raw',new TextEncoder().encode(p),'PBKDF2',false,['deriveBits']);
return hex(await crypto.subtle.deriveBits({name:'PBKDF2',hash:'SHA-256',salt:new TextEncoder().encode(salt),iterations:10000},k,256))}
export default{async fetch(req,env){try{return await api(req,env)}catch(e){console.log(e);return J({error:'Server error'},500)}}};
async function api(req,env){
const u=new URL(req.url),p=u.pathname.replace('/api/',''),db=env.DB,now=Date.now();
const q=(s,...a)=>db.prepare(s).bind(...a);
const b=req.method==='POST'?await req.json():{};
const addUser=async(x,role)=>{if(!x.userid||!x.email||String(x.password).length<8)return J({error:'User ID, email and an 8+ character password are required'},400);
 const s=crypto.randomUUID();
 const r=await q('INSERT OR IGNORE INTO users(userid,name,email,role,hash,salt) VALUES(?,?,?,?,?,?)',x.userid,x.name||x.userid,x.email,role,await pw(x.password,s),s).run();
 return r.meta.changes?J({ok:1}):J({error:'User ID already exists'},409)};
if(p==='setup'){if(!env.SETUP_KEY||b.key!==env.SETUP_KEY||await q('SELECT 1 FROM users').first())return J({error:'Not allowed'},403);return addUser(b,'admin')}
if(p==='login'){const x=await q('SELECT * FROM users WHERE userid=? AND active=1',b.userid||'').first();
 if(x&&x.locked>now)return J({error:'Too many tries. Wait 15 minutes'},429);
 if(!x||x.hash!==await pw(String(b.password),x.salt)){if(x)await q('UPDATE users SET locked=CASE WHEN fails>=4 THEN ? ELSE 0 END,fails=(fails+1)%5 WHERE id=?',now+9e5,x.id).run();return J({error:'Wrong user ID or password'},401)}
 const t=crypto.randomUUID()+crypto.randomUUID();
 await q('INSERT INTO sessions VALUES(?,?,?)',await sha(t),x.id,now+30*864e5).run();
 await q('UPDATE users SET fails=0 WHERE id=?',x.id).run();
 return J({token:t,role:x.role,name:x.name})}
if(p==='forgot'){const x=await q('SELECT * FROM users WHERE userid=? AND active=1',b.userid||'').first();
 if(x&&x.code_exp<now+84e4){const c=String(crypto.getRandomValues(new Uint32Array(1))[0]%1e6).padStart(6,'0');
  await q('UPDATE users SET code=?,code_exp=?,tries=0 WHERE id=?',await sha(c),now+9e5,x.id).run();
  await fetch('https://api.brevo.com/v3/smtp/email',{method:'POST',headers:{'api-key':env.BREVO_KEY,'content-type':'application/json'},body:JSON.stringify({sender:{email:env.MAIL_FROM},to:[{email:x.email}],subject:'Mastain Survey password code',textContent:`Your code is ${c}. It is valid for 15 minutes.`})})}
 return J({ok:1})}
if(p==='reset'){const x=await q('SELECT * FROM users WHERE userid=? AND active=1',b.userid||'').first();
 if(!x||x.code_exp<now||x.tries>=5||String(b.password).length<8||x.code!==await sha(String(b.code))){if(x)await q('UPDATE users SET tries=tries+1 WHERE id=?',x.id).run();return J({error:'Wrong or expired code, or password under 8 characters'},400)}
 await db.batch([q('UPDATE users SET hash=?,code_exp=0,fails=0,locked=0 WHERE id=?',await pw(b.password,x.salt),x.id),q('DELETE FROM sessions WHERE uid=?',x.id)]);return J({ok:1})}
const t=(req.headers.get('authorization')||'').slice(7);
const me=await q('SELECT users.* FROM sessions JOIN users ON users.id=uid WHERE token=? AND exp>? AND active=1',await sha(t),now).first();
if(!me)return J({error:'Please sign in'},401);
const admin=me.role==='admin';
if(p==='config'){const r=await q('SELECT * FROM settings').all();return J(Object.fromEntries(r.results.map(x=>[x.k,JSON.parse(x.v)])))}
if(p==='outlets'){const at=+u.searchParams.get('at')||0,id=u.searchParams.get('id')||'';
 return J((await q('SELECT * FROM outlets WHERE synced_at>?1 OR (synced_at=?1 AND id>?2) ORDER BY synced_at,id LIMIT 1000',at,id).all()).results)}
if(p==='sync'){const s=[];
 for(const o of (b.outlets||[]).slice(0,20))s.push(q(`INSERT INTO outlets VALUES(?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11,?12,?13,?14,?15) ON CONFLICT(id) DO UPDATE SET name=?2,type=?3,owner=?4,contact=?5,lat=?6,lng=?7,sells_milk=?8,milk=?9,sells_dairy=?10,dairy=?11,cooler=?12,changed_by=?13,changed_at=?14,synced_at=?15 WHERE ?14>=outlets.changed_at`,
  o.id,o.name,o.type,o.owner,o.contact,o.lat,o.lng,o.sells_milk?1:0,JSON.stringify(o.milk||[]),o.sells_dairy?1:0,o.dairy||'',o.cooler?1:0,me.name,Math.min(+o.changed_at||now,now),now));
 for(const v of (b.visits||[]).slice(0,20))s.push(q('INSERT OR IGNORE INTO visits VALUES(?,?,?,?,?,?,?,?,?)',v.id,v.outlet_id,me.id,v.lat,v.lng,v.at,v.time_verified?1:0,v.remarks||'',JSON.stringify(v.snapshot||{})));
 if(s.length)await db.batch(s);return J({ok:1})}
if(p==='visits'){const from=+u.searchParams.get('from')||0,to=+u.searchParams.get('to')||now;
 return J((await q(`SELECT v.*,u.name AS salesman,o.name,o.type,o.owner,o.contact,o.sells_milk,o.milk,o.sells_dairy,o.dairy,o.cooler,o.changed_by,o.changed_at FROM visits v JOIN users u ON u.id=v.uid LEFT JOIN outlets o ON o.id=v.outlet_id WHERE v.at BETWEEN ? AND ? AND (?=1 OR v.uid=?) ORDER BY v.at DESC LIMIT 5000`,from,to,admin?1:0,me.id).all()).results)}
if(!admin)return J({error:'Admin only'},403);
if(p==='users'){if(req.method==='POST')return addUser(b,b.role==='admin'?'admin':'salesman');return J((await q('SELECT id,userid,name,email,role,active FROM users').all()).results)}
if(p==='toggle'){if(b.id===me.id)return J({error:'You cannot disable yourself'},400);await q('UPDATE users SET active=1-active WHERE id=?',b.id).run();return J({ok:1})}
if(p==='settings'){const r=Math.min(500,Math.max(5,+b.radius||30));
 await db.batch([['radius',r],['types',b.types],['brands',b.brands]].map(([k,v])=>q('UPDATE settings SET v=? WHERE k=?',JSON.stringify(v),k)));return J({ok:1})}
return J({error:'Not found'},404)}
