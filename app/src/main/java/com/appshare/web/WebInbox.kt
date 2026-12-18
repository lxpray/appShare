package com.appshare.web

/** 电脑浏览器访问手机 IP:端口 时展示的「局域网收件箱」单文件网页（无外部依赖，按浏览器语言显示中文或英文） */
object WebInbox {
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
<title>${t("appShare 局域网收件箱", "appShare Web Inbox")}</title>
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
.row{display:flex;align-items:center;justify-content:space-between;margin-bottom:12px}
.row h2{margin:0}
button{border:0;border-radius:10px;padding:7px 12px;font-size:12px;font-weight:600;cursor:pointer;background:#eef0f6;color:#374151}
button.primary{background:#4f46e5;color:#fff}
.drop{border:2px dashed #c7d2fe;border-radius:16px;background:#f8f9ff;padding:30px 16px;text-align:center;cursor:pointer;transition:.2s;color:#4f46e5;font-size:14px;font-weight:600}
.drop.over{background:#eef2ff;border-color:#4f46e5}
.drop small{display:block;font-weight:400;color:#6b7280;font-size:12px;margin-top:6px}
.item{display:flex;align-items:center;gap:10px;padding:10px 0;border-top:1px solid #eef0f6}
.item:first-child{border-top:0}
.icon{width:36px;height:36px;border-radius:11px;background:#eef2ff;color:#4f46e5;display:flex;align-items:center;justify-content:center;font-size:15px;flex:none}
.meta{flex:1;min-width:0}
.name{font-size:13px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.size{font-size:11px;color:#6b7280;margin-top:2px}
.bar{height:5px;border-radius:9px;background:#eef0f6;overflow:hidden;margin-top:6px}
.bar i{display:block;height:100%;width:0;background:#4f46e5;transition:width .15s}
.dl{color:#4f46e5;text-decoration:none;font-size:12px;font-weight:600;padding:6px 10px;border-radius:9px;background:#eef2ff;flex:none}
.empty{color:#6b7280;font-size:12px;padding:12px 0}
.foot{color:#9ca3af;font-size:11px;text-align:center;margin-top:10px;line-height:1.7}
.ok{color:#16a34a}.err{color:#dc2626}
</style>
</head>
<body>
<header>
  <div class="wrap brand">
    <div class="logo">&#8644;</div>
    <div>
      <h1>${t("appShare 局域网收件箱", "appShare Web Inbox")}</h1>
      <div class="sub">${t("设备：", "Device: ")}$safeName · ${t("同一 Wi-Fi 下可直接与手机互传文件", "Transfer files with this phone over the same Wi-Fi")}</div>
    </div>
  </div>
</header>
<main>
  <section class="card">
    <h2>${t("取件码取件", "Pick up with code")}</h2>
    <div style="display:flex;gap:8px">
      <input id="pickupCode" inputmode="numeric" maxlength="6" placeholder="${t("输入 6 位取件码", "Enter 6-digit pickup code")}" style="flex:1;min-width:0;border:1px solid #e5e7eb;border-radius:10px;padding:9px 12px;font-size:14px;outline:none">
      <button class="primary" id="pickupBtn" type="button">${t("取件", "Open")}</button>
    </div>
    <div id="pickupMsg" class="size" style="margin-top:8px">${t("手机「共享 → 分享箱」创建取件码后，可在此输入取件码打开取件箱下载文件", "Create a pickup code on the phone under Share → Share box, then enter it here to download files")}</div>
  </section>
  <section class="card">
    <h2>${t("上传到手机", "Upload to phone")}</h2>
    <div id="drop" class="drop">${t("点击选择文件，或将文件拖到此处", "Click to choose files, or drag and drop them here")}
      <small>${t("支持多选，保存到手机「下载/appShare」，并在 appShare 文件页显示记录", "Multiple files supported. Saved to Downloads/appShare on the phone and listed on the Files tab.")}</small>
    </div>
    <input id="file" type="file" multiple hidden>
    <div id="queue"></div>
  </section>
  <section class="card">
    <div class="row">
      <h2>${t("从手机下载", "Download from phone")}</h2>
      <button id="refresh" type="button">${t("刷新", "Refresh")}</button>
    </div>
    <div id="files"><div class="empty">${t("正在读取手机共享文件…", "Loading shared files…")}</div></div>
  </section>
  <div class="foot">${t("appShare · 数据只在局域网内传输，不经过外网服务器", "appShare · Data travels only over your local network, never through an external server")}</div>
</main>
<script>
(function(){
  var EN=${if (en) "true" else "false"};
  function T(zh,eng){return EN?eng:zh;}
  var drop=document.getElementById('drop'), input=document.getElementById('file'), queue=document.getElementById('queue');
  drop.onclick=function(){input.click();};
  drop.ondragover=function(e){e.preventDefault();drop.classList.add('over');};
  drop.ondragleave=function(){drop.classList.remove('over');};
  drop.ondrop=function(e){e.preventDefault();drop.classList.remove('over');uploadAll(e.dataTransfer.files);};
  input.onchange=function(){uploadAll(input.files);input.value='';};
  function fmt(n){
    if(n<1024)return n+' B';
    if(n<1048576)return (n/1024).toFixed(0)+' KB';
    if(n<1073741824)return (n/1048576).toFixed(1)+' MB';
    return (n/1073741824).toFixed(2)+' GB';
  }
  function esc(el,txt){el.textContent=txt;return el;}
  function uploadAll(files){
    for(var i=0;i<files.length;i++){uploadOne(files[i]);}
  }
  function uploadOne(file){
    var row=document.createElement('div');row.className='item';
    var ico=document.createElement('div');ico.className='icon';ico.textContent='↑';
    var meta=document.createElement('div');meta.className='meta';
    var name=document.createElement('div');name.className='name';esc(name,file.name);
    var size=document.createElement('div');size.className='size';esc(size,'0% · '+fmt(file.size));
    var bar=document.createElement('div');bar.className='bar';var fill=document.createElement('i');bar.appendChild(fill);
    meta.appendChild(name);meta.appendChild(size);meta.appendChild(bar);
    row.appendChild(ico);row.appendChild(meta);queue.insertBefore(row,queue.firstChild);
    var xhr=new XMLHttpRequest();
    xhr.open('POST','/api/upload?name='+encodeURIComponent(file.name));
    xhr.setRequestHeader('Content-Type','application/octet-stream');
    xhr.upload.onprogress=function(e){
      if(!e.lengthComputable)return;
      var p=Math.round(e.loaded*100/e.total);
      fill.style.width=p+'%';
      size.textContent=p+'% · '+fmt(e.loaded)+' / '+fmt(e.total);
    };
    xhr.onload=function(){
      try{
        var r=JSON.parse(xhr.responseText||'{}');
        if(xhr.status===200&&r.ok){
          fill.style.width='100%';ico.textContent='✓';ico.style.background='#dcfce7';ico.style.color='#16a34a';
          size.textContent=T('上传完成','Uploaded')+' · '+fmt(r.size||file.size);size.className='size ok';
        }else{
          fail(r.error||('HTTP '+xhr.status));
        }
      }catch(err){fail(T('返回异常','Bad response'));}
    };
    xhr.onerror=function(){fail(T('网络错误','Network error'));};
    function fail(msg){
      ico.textContent='!';ico.style.background='#fee2e2';ico.style.color='#dc2626';
      size.textContent=T('上传失败：','Upload failed: ')+msg;size.className='size err';
    }
    xhr.send(file);
  }
  var filesBox=document.getElementById('files');
  function loadList(){
    filesBox.innerHTML='<div class="empty">'+T('正在读取手机共享文件…','Loading shared files…')+'</div>';
    fetch('/api/shared').then(function(r){return r.json();}).then(function(list){
      if(!Array.isArray(list)||list.length===0){
        filesBox.innerHTML='<div class="empty">'+T('手机「共享」页还没有共享文件，可在手机上点「添加文件」后再刷新。','No shared files yet. Tap Add files on the phone, then refresh.')+'</div>';
        return;
      }
      filesBox.innerHTML='';
      list.forEach(function(f){
        var row=document.createElement('div');row.className='item';
        var ico=document.createElement('div');ico.className='icon';ico.textContent=(f.kind==='app')?'A':'F';
        var meta=document.createElement('div');meta.className='meta';
        var nm=document.createElement('div');nm.className='name';esc(nm,f.name||T('未命名','Unnamed'));
        var sz=document.createElement('div');sz.className='size';esc(sz,fmt(f.size||0)+(f.versionName?(' · v'+f.versionName):''));
        meta.appendChild(nm);meta.appendChild(sz);
        var a=document.createElement('a');a.className='dl';a.textContent=T('下载','Download');
        a.href='/api/file/'+encodeURIComponent(f.token);
        row.appendChild(ico);row.appendChild(meta);row.appendChild(a);
        filesBox.appendChild(row);
      });
    }).catch(function(){
      filesBox.innerHTML='<div class="empty">'+T('读取失败，请确认手机端 appShare 正在运行。','Failed to load. Make sure appShare is running on the phone.')+'</div>';
    });
  }
  document.getElementById('refresh').onclick=loadList;
  loadList();
  var pickupInput=document.getElementById('pickupCode');
  var pickupMsg=document.getElementById('pickupMsg');
  function goPickup(){
    var c=(pickupInput.value||'').trim();
    if(!/^\d{6}$/.test(c)){pickupMsg.textContent=T('请输入 6 位数字取件码','Enter a 6-digit pickup code');pickupMsg.className='size err';return;}
    location.href='/box?code='+encodeURIComponent(c);
  }
  document.getElementById('pickupBtn').onclick=goPickup;
  pickupInput.addEventListener('keydown',function(e){if(e.key==='Enter')goPickup();});
})();
</script>
</body>
</html>"""
    }
}
