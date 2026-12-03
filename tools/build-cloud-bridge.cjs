const fs=require('node:fs');
const path=require('node:path');
const {spawnSync}=require('node:child_process');
const {randomUUID}=require('node:crypto');
const root=path.resolve(__dirname,'..');
if(!process.argv[2]||!process.env.JAVA_HOME)throw Error('Usage: node tools/build-cloud-bridge.cjs <LocalVideo> (set JAVA_HOME)');
const local=path.resolve(process.argv[2]),sdk=path.join(local,'tools','.android-build');
const stage=path.join(root,'build','bridge-'+randomUUID()),src=path.join(stage,'src'),classes=path.join(stage,'classes');
fs.mkdirSync(classes,{recursive:true});fs.cpSync(path.join(local,'native','tvbox','src'),src,{recursive:true});
const bridge=path.join(src,'io/localvideo/tvbox/Bridge.java');
let text=fs.readFileSync(bridge,'utf8');
function replace(old,value){if(!text.includes(old))throw Error('Incompatible LocalVideo bridge source');text=text.replace(old,()=>value);}
replace('String key = jarSpec + "|" + site.optString("key");','String key = jarSpec + "|" + digest(site.toString().getBytes("UTF-8"), "SHA-256");');
replace('    private final Map<String,Object> spiders', '    private final Map<String,String> jarDigests = new HashMap<>();\n    private final Map<String,Object> spiders');
replace('        Object spider = spiders.get(key);', `        String cloudPin = site.optString("cloudJarSha256");
        if (!cloudPin.isEmpty() && (!cloudPin.matches("(?i)[a-f0-9]{64}") ||
            jarDigests.containsKey(jarSpec) && !cloudPin.equalsIgnoreCase(jarDigests.get(jarSpec))))
            throw new IOException("网盘插件完整性校验失败");
        Object spider = spiders.get(key);`);
replace('                File jar = download(jarSpec);', `                File jar = download(jarSpec);
                String jarDigest = digest(jar, "SHA-256");
                if (!cloudPin.isEmpty() && !cloudPin.equalsIgnoreCase(jarDigest)) throw new IOException("网盘插件完整性校验失败");
                jarDigests.put(jarSpec, jarDigest);`);
replace('            case "detail":',`            case "cloudAction":
                String payload = args.getString("payload");
                if (payload.trim().isEmpty() || payload.length() > 16384) throw new IOException("网盘登录请求无效");
                return invoke(spider, "action", new Class[]{String.class}, payload);
            case "detail":`);
replace('                android.util.Log.e("TVBoxBridge", "Plugin request failed", error);',String.raw`                if (payload.contains("\"action\":\"cloudAction\"") || payload.contains("\"cloudJarSha256\":")) {
                    try { results.put(id, new JSONObject().put("ok", false).put("error", "此插件无法完成网盘操作").toString()); } catch (Exception ignored) {}
                    return;
                }
                android.util.Log.e("TVBoxBridge", "Plugin request failed", error);`);
replace('    public String getProxyUrl()',`    public android.graphics.Bitmap cloudQr(String url, int size) throws Exception {
        if (size < 120 || size > 768 || url == null || url.length() > 2048) throw new IOException("二维码参数无效");
        com.google.zxing.common.BitMatrix bits = new com.google.zxing.qrcode.QRCodeWriter()
            .encode(url, com.google.zxing.BarcodeFormat.QR_CODE, size, size);
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) pixels[y * size + x] = bits.get(x, y) ? 0xff000000 : 0xffffffff;
        return android.graphics.Bitmap.createBitmap(pixels, size, size, android.graphics.Bitmap.Config.ARGB_8888);
    }
    public String getProxyUrl()`);
fs.writeFileSync(bridge,text);
const walk=dir=>fs.readdirSync(dir,{withFileTypes:true}).flatMap(entry=>entry.isDirectory()?walk(path.join(dir,entry.name)):[path.join(dir,entry.name)]);
function run(bin,args){const result=spawnSync(path.join(process.env.JAVA_HOME,'bin',bin+'.exe'),args,{stdio:'inherit'});if(result.error)throw result.error;if(result.status!==0)throw Error('Bridge build failed: '+bin);}
const dependencies=['gson','okhttp','okio','zxing','slf4j-api','slf4j-nop'].map(name=>path.join(sdk,name+'.jar'));
const platform=path.join(sdk,'android35.jar'),out=path.join(stage,'bridge.jar');
run('javac',['-encoding','UTF-8','--release','8','-Xlint:-options','-classpath',[platform,...dependencies].join(path.delimiter),'-d',classes,...walk(src).filter(file=>file.endsWith('.java'))]);
run('java',['-cp',path.join(sdk,'r8.jar'),'com.android.tools.r8.D8','--min-api','23','--lib',platform,'--output',out,...walk(classes).filter(file=>file.endsWith('.class')),...dependencies]);
console.log(out);
