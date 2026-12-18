package com.appshare.web

/** 浏览器访问 /box 时的「取件码取件」页面（无外部依赖，按浏览器语言显示中文或英文） */
object BoxWeb {
    fun html(deviceName: String, en: Boolean = false): String {
        val safeName = deviceName
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
        fun t(zh: String, e: String): String = if (en) e else zh
        return """<!doctype html>
<html lang="${if (en) "en" else "zh-CN"}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${t("appShare 取件箱", "appShare Pickup")}</title>
<style>
*{box-sizing:border-box}
body{margin:0;background:#f5f6fa;color:#111827;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC","Microsoft YaHei",sans-serif}
header{background:linear-gradient(120deg,#4f46e5,#0ea5e9 55%,#06b6d4);color:#fff;padding:28px 20px 34px}
.wrap{max-width:760px;margin:0 auto}
.brand{display:flex;align-items:center;gap:12px}
.logo{width:42px;height:42px;border-radius:13px;background:rgba(255,255,255,.2);display:flex;align-items:center;justify-content:center;font-size:22px;font-weight:700}
h1{font-size:20px;margin:0;font-weight:700}
.sub{font-size:12px;opacity:.85;margin-top:3px}
main{max-width:760px;margin:-18px auto 0;padding:0 16px 36px}
.card{background:#fff;border-radius:20px;padding:18px;margin-bottom:14px;box-shadow:0 6px 24px rgba(17,24,39,.06)}
h2{font-size:15px;margin:0 0 12px;font-weight:700}
.code-row{display:flex;gap:8px}
input{flex:1;min-width:0;border:1px solid #e5e7eb;border-radius:12px;padding:12px 14px;font-size:16px;letter-spacing:2px;outline:none}
input:focus{border-color:#4f46e5}
button{border:0;border-radius:12px;padding:12px 18px;font-size:14px;font-weight:600;cursor:pointer;background:#eef0f6;color:#374151}
button.primary{background:#4f46e5;color:#fff}
button:disabled{opacity:.55;cursor:default}
.box-head{display:flex;align-items:flex-start;justify-content:space-between;gap:12px;margin-bottom:12px}
.box-title{font-size:16px;font-weight:700;word-break:break-all}
.box-meta{font-size:12px;color:#6b7280;margin-top:4px;line-height:1.6}
.code-badge{background:#eef2ff;color:#4f46e5;font-weight:700;font-size:15px;letter-spacing:2px;border-radius:10px;padding:6px 10px;flex:none}
.item{display:flex;align-items:center;gap:10px;padding:11px 0;border-top:1px solid #eef0f6}
.icon{width:36px;height:36px;border-radius:11px;background:#eef2ff;color:#4f46e5;display:flex;align-items:center;justify-content:center;font-size:15px;flex:none}
.meta{flex:1;min-width:0}
.name{font-size:13px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.size{font-size:11px;color:#6b7280;margin-top:2px}
.dl{color:#4f46e5;text-decoration:none;font-size:12px;font-weight:600;padding:7px 12px;border-radius:9px;background:#eef2ff;flex:none}
.dl.used{color:#9ca3af;background:#f3f4f6}
.msg{font-size:12px;line-height:1.7;color:#6b7280;margin-top:10px}
.msg.err{color:#dc2626}
.msg.ok{color:#16a34a}
.tip{background:#f8f9ff;border:1px solid #e0e7ff;border-radius:14px;padding:10px 12px;font-size:12px;color:#4f46e5;line-height:1.7;margin-top:12px}
.foot{color:#9ca3af;font-size:11px;text-align:center;margin-top:10px;line-height:1.7}
.hidden{display:none}
</style>
</head>
<body>
<header>
  <div class="wrap brand">
    <div class="logo">&#8635;</div>
    <div>
      <h1>${t("appShare 分享箱取件", "appShare Share Box")}</h1>
      <div class="sub">${t("设备：", "Device: ")}$safeName · ${t("输入手机分享箱的 6 位取件码即可下载", "Enter the 6-digit pickup code to download")}</div>
    </div>
  </div>
</header>
<main>
  <section class="card" id="inputCard">
    <h2>${t("输入取件码", "Enter pickup code")}</h2>
    <div class="code-row">
      <input id="codeInput" inputmode="numeric" maxlength="6" autocomplete="off" placeholder="${t("6 位数字取件码", "6-digit pickup code")}">
      <button class="primary" id="openBtn" type="button">${t("取件", "Open")}</button>
    </div>
    <div id="inputMsg" class="msg">${t("请向分享方索取分享箱取件码（在对方手机 appShare「共享 → 分享箱」中查看）", "Ask the sender for the pickup code (shown in appShare under Share → Share box)")}</div>
  </section>
  <section class="card hidden" id="boxCard">
    <div class="box-head">
      <div>
        <div class="box-title" id="boxTitle"></div>
        <div class="box-meta" id="boxMeta"></div>
      </div>
      <div class="code-badge" id="boxCode"></div>
    </div>
    <div id="fileList"></div>
    <div class="tip" id="boxTip"></div>
    <div class="msg" id="boxMsg"></div>
  </section>
  <div class="foot">${t("appShare · 数据只在局域网内传输，不经过外网服务器", "appShare · Data travels only over your local network, never through an external server")}</div>
</main>
<script>
(function(){
  var EN=${if (en) "true" else "false"};
  function T(zh,eng){return EN?eng:zh;}
  var codeInput=document.getElementById('codeInput');
  var openBtn=document.getElementById('openBtn');
  var inputMsg=document.getElementById('inputMsg');
  var boxCard=document.getElementById('boxCard');
  var fileList=document.getElementById('fileList');
  var boxMsg=document.getElementById('boxMsg');
  var currentCode='';
  var singleUse=false;

  function fmt(n){
    if(n<1024)return n+' B';
    if(n<1048576)return (n/1024).toFixed(0)+' KB';
    if(n<1073741824)return (n/1048576).toFixed(1)+' MB';
    return (n/1073741824).toFixed(2)+' GB';
  }
  function remainText(ms){
    if(ms<0)return T('永久有效（直到分享方手动停止）','Never expires (until the sender stops sharing)');
    var s=Math.floor(ms/1000);
    if(s<=0)return T('已过期','Expired');
    if(s<60)return T('剩余 ','')+s+T(' 秒',' s left');
    var m=Math.floor(s/60);
    if(m<60)return T('剩余 ','')+m+T(' 分钟',' min left');
    var h=Math.floor(m/60);
    return T('剩余 ','')+h+T(' 小时 ',' h ')+(m%60)+T(' 分钟',' min left');
  }
  function setInputMsg(t,cls){
    inputMsg.textContent=t;
    inputMsg.className='msg'+(cls?(' '+cls):'');
  }
  function openBox(code, silent){
    code=(code||'').trim();
    if(!/^\d{6}$/.test(code)){
      setInputMsg(T('请输入 6 位数字取件码','Enter a 6-digit pickup code'),'err');
      return;
    }
    openBtn.disabled=true;
    if(!silent)setInputMsg(T('正在验证取件码…','Checking code…'),'');
    fetch('/api/box/open',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({code:code})})
      .then(function(r){return r.json();})
      .then(function(r){
        openBtn.disabled=false;
        if(!r.ok){
          boxCard.classList.add('hidden');
          setInputMsg(r.message||T('取件码无效','Invalid pickup code'),'err');
          return;
        }
        currentCode=r.code||code;
        singleUse=!!r.singleUse;
        renderBox(r);
        if(!silent)setInputMsg('');
      })
      .catch(function(){
        openBtn.disabled=false;
        setInputMsg(T('连接手机失败，请确认与手机在同一个 Wi-Fi 且 appShare 正在运行','Cannot reach the phone. Make sure you are on the same Wi-Fi and appShare is running.'),'err');
      });
  }
  function renderBox(r){
    boxCard.classList.remove('hidden');
    document.getElementById('boxTitle').textContent=r.title||T('分享箱','Share box');
    document.getElementById('boxCode').textContent=(r.code||'').replace(/(\d{3})(\d{3})/,'$1 $2');
    var meta=T('来自 ','From ')+r.device+' · '+remainText(r.remainingMs);
    document.getElementById('boxMeta').textContent=meta;
    fileList.innerHTML='';
    var files=r.files||[];
    if(files.length===0){
      boxMsg.textContent=T('分享箱里没有可下载的文件','No files available in this share box');
      boxMsg.className='msg err';
    }else{
      boxMsg.textContent='';
      boxMsg.className='msg';
    }
    files.forEach(function(f){
      var row=document.createElement('div');row.className='item';
      var ico=document.createElement('div');ico.className='icon';ico.textContent='F';
      var metaEl=document.createElement('div');metaEl.className='meta';
      var nm=document.createElement('div');nm.className='name';nm.textContent=f.name;
      var sz=document.createElement('div');sz.className='size';sz.textContent=fmt(f.size||0);
      metaEl.appendChild(nm);metaEl.appendChild(sz);
      row.appendChild(ico);row.appendChild(metaEl);
      if(f.downloaded&&singleUse){
        var used=document.createElement('span');used.className='dl used';used.textContent=T('已取走','Taken');
        row.appendChild(used);
      }else{
        var a=document.createElement('a');a.className='dl';a.textContent=T('下载','Download');
        a.href='/api/box/file/'+encodeURIComponent(f.token)+'?code='+encodeURIComponent(currentCode);
        a.setAttribute('download',f.name||'download');
        a.onclick=function(){
          if(singleUse){
            setTimeout(function(){openBox(currentCode,true);},1800);
          }
        };
        row.appendChild(a);
      }
      fileList.appendChild(row);
    });
    var tip='';
    if(singleUse){
      tip=T('这是一次性取件箱：每个文件只能下载一次，全部取完后取件码会自动失效。下载后页面会自动刷新状态。','One-time pickup: each file can be downloaded only once. The code becomes invalid after all files are taken. The page refreshes automatically after download.');
    }else{
      tip=T('在有效期内可重复下载；分享方手动停止或过期后取件码失效。','You can download again while the box is valid. The code stops working when the sender stops sharing or the box expires.');
    }
    document.getElementById('boxTip').textContent=tip;
  }
  openBtn.onclick=function(){openBox(codeInput.value);};
  codeInput.addEventListener('keydown',function(e){if(e.key==='Enter')openBox(codeInput.value);});
  var m=/[?&]code=(\d{6})/.exec(location.search);
  if(m){
    codeInput.value=m[1];
    openBox(m[1]);
  }
})();
</script>
</body>
</html>"""
    }
}
