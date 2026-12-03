import { createHash } from 'node:crypto'
import { mkdir, readFile, writeFile } from 'node:fs/promises'
import { resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../', import.meta.url))
const file = 'LivingRoomCinema-Mobile.apk'
const packageName = 'cn.localvideo.mobile'
const netlify = 'https://livingroom-cinema-mobile.netlify.app/updates/'
const github = 'https://github.com/zaiming11/tv-app-mobile/releases/download/'
const notes = process.argv.slice(2).join(' ').trim()
if (!notes) throw new Error('请传入此版本的更新说明。')
const manifest = await readFile(resolve(root, 'app/src/main/AndroidManifest.xml'), 'utf8')
const version = manifest.match(/android:versionName="(\d+\.\d+\.\d+)"/)?.[1]
const versionCode = Number(manifest.match(/android:versionCode="([1-9]\d*)"/)?.[1])
if (!version || !Number.isSafeInteger(versionCode) || !manifest.includes(`package="${packageName}"`)) {
  throw new Error('AndroidManifest.xml 必须含正确的手机版包名、版本名与版本号。')
}
const apk = await readFile(resolve(root, 'output/release', file))
if (apk.subarray(0, 4).toString('hex') !== '504b0304') throw new Error('未找到有效的发布 APK。')
const sha256 = createHash('sha256').update(apk).digest('hex')
const size = apk.length
const encode = (downloadUrl) => JSON.stringify({
  schemaVersion: 1,
  platforms: { androidMobile: { packageName, version, versionCode, file, size, sha256, downloadUrl, notes } }
}, null, 2) + '\n'
const stage = resolve(root, 'output/netlify')
await mkdir(resolve(stage, 'updates'), { recursive: true })
await writeFile(resolve(stage, 'updates', file), apk)
await writeFile(resolve(stage, 'updates/version.json'), encode(netlify + file))
await writeFile(resolve(stage, '_redirects'), `/ /updates/${file} 302\n`)
await writeFile(resolve(stage, '_headers'), `/updates/version.json\n  Cache-Control: no-cache\n/updates/${file}\n  Content-Type: application/vnd.android.package-archive\n  Content-Disposition: attachment; filename="${file}"\n  Cache-Control: no-cache\n`)
await writeFile(resolve(root, 'updates/version.json'), encode(`${github}v${version}/${file}`))
await writeFile(resolve(root, 'output/release/SHA256SUMS.txt'), `${sha256}  ${file}\n`)
console.log(`Staged ${version} (${versionCode}): ${size} bytes, SHA-256 ${sha256}`)
