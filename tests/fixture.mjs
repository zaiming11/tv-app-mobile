import http from 'node:http';
import fs from 'node:fs';
const base=process.env.TV_SMOKE_ORIGIN||'http://127.0.0.1:18766', video=process.argv[2], jar=process.argv[3];
const vod={vod_id:'sample',vod_pic:base+'/poster.png',vod_name:process.env.TV_SMOKE_LONG_TITLE||'客厅测试样片',vod_remarks:'第 2 集 / 第 10 集',vod_play_from:'主线路$$$备用线路',vod_play_url:'第 2 集$'+base+'/movie.mp4#第 10 集$'+base+'/movie.mp4?episode=10$$$正片$'+base+'/movie.mp4'};
const config=`{ // JSON5 test fixture
  spider:'./spider.jar', sites:[{name:'样片站点',key:'sample',type:1,api:'./api?token=fixed',header:{Referer:'https://smoke.invalid/'}},
  {name:'解析站点',key:'parsed',type:4,api:'./api4',header:{Referer:'https://smoke.invalid/'}},
  {name:'XML 站点',key:'xml',type:0,api:'./rss'}, {name:'插件站点',key:'spider',type:3,api:'csp_LivingRoomTest',ext:'${base}'},],
  lives:[{name:'演示直播',url:'./live.m3u'},],}`;
http.createServer((req,res)=>{
  const u=new URL(req.url,base);console.log(u.pathname,u.search,req.headers.range||'');
  const json=d=>res.writeHead(200,{'Content-Type':'application/json'}).end(JSON.stringify(d));
  if(u.pathname==='/warehouse.json')return json({urls:[{name:'家庭测试仓库',url:'./config.json'}]});
  if(u.pathname==='/poster.png'){
    if(req.headers.referer!=='https://smoke.invalid/')return res.writeHead(403).end();
    const png=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aFYsAAAAASUVORK5CYII=','base64');
    return res.writeHead(200,{'Content-Type':'image/png'}).end(png);
  }
  if(['/parse-chain.json','/web-sniff.json'].includes(u.pathname)){
    const sniff=u.pathname==='/web-sniff.json';
    return json({sites:[{name:sniff?'网页嗅探测试':'多解析测试',key:'parse-smoke',type:4,api:`./api4?scenario=${sniff?'sniff':'chain'}`,header:{Referer:'https://smoke.invalid/'}}],
      parses:sniff?[]:[{type:1,url:'./parser-fails?url='},{type:1,url:'./parser-ok?url='}]});
  }
  if(u.pathname==='/parser-fails')return res.writeHead(502).end();
  if(u.pathname==='/parser-ok')return json({code:200,data:{url:'/movie.mp4?parser=second'}});
  if(u.pathname==='/watch.html')return res.writeHead(200,{'Content-Type':'text/html; charset=utf-8'}).end('<!doctype html><video muted autoplay preload="auto" src="/movie.mp4?web=1"></video>');
  if(u.pathname==='/config.json')return res.writeHead(200).end(config);
  if(u.pathname==='/live.m3u')return res.writeHead(200).end(`#EXTM3U\n#EXTINF:-1 group-title="演示",测试频道\n${base}/movie.mp4\n另一个分组,#genre#\n测试频道 2,${base}/movie.mp4?channel=2\n`);
  if(u.pathname==='/rss')return res.writeHead(200).end(`<rss><class><ty id="9">XML 分类</ty></class><list page="1" pagecount="1"><video><id>a</id><name>XML 样片</name><dl><dd flag="默认"><![CDATA[正片$${base}/movie.mp4]]></dd></dl></video></list></rss>`);
  if(['/api','/api4'].includes(u.pathname)){
    if(req.headers.referer!=='https://smoke.invalid/'||u.pathname==='/api'&&u.searchParams.get('token')!=='fixed')return res.writeHead(403).end();
    if(u.searchParams.has('play'))return json(u.searchParams.has('scenario')?{url:base+'/watch.html',parse:1}:{url:base+'/movie.mp4?parsed=1',parse:0});
    const item=u.pathname==='/api4'?{...vod,vod_play_url:'解析剧集$opaque-episode',vod_play_from:'默认'}:vod;
    return json({class:[{type_id:'1',type_name:'测试分类'}],page:1,pagecount:1,list:u.searchParams.get('wd')==='nothing'?[]:[item]});
  }
  if(u.pathname==='/spider.jar'&&jar)return fs.createReadStream(jar).pipe(res.writeHead(200));
  if(u.pathname==='/movie.mp4'){
    if(u.searchParams.get('episode')==='10'&&req.headers.referer!=='https://smoke.invalid/')return res.writeHead(403).end();
    const size=fs.statSync(video).size, m=/^bytes=(\d+)-(\d*)$/.exec(req.headers.range||'');
    const start=m?Number(m[1]):0,end=m&&m[2]?Math.min(Number(m[2]),size-1):size-1;
    if(start>=size||start>end)return res.writeHead(416,{'Content-Range':`bytes */${size}`}).end();
    res.writeHead(m?206:200,{'Content-Type':'video/mp4','Content-Length':end-start+1,'Accept-Ranges':'bytes',...(m?{'Content-Range':`bytes ${start}-${end}/${size}`}:{})});
    return req.method==='HEAD'?res.end():fs.createReadStream(video,{start,end}).pipe(res);
  }
  res.writeHead(404).end();
}).listen(18766,'127.0.0.1',()=>console.log('Local TVBox fixture ready',base));
