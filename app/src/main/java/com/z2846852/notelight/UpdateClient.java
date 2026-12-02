package com.z2846852.notelight;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Queries the latest successful main-branch GitHub Actions build and extracts its APK. */
final class UpdateClient {
    private static final String API = "https://api.github.com/repos/z2846852/mid";
    private static final long MAX_ARCHIVE = 150L * 1024 * 1024;
    private static final long MAX_APK = 120L * 1024 * 1024;

    interface Progress { void onBytes(String method, long bytes, long total); }
    static final class Build {
        final String sha, title, date, digest;
        final int number;
        final long artifactId, size;
        JSONObject release, manifest;
        Build(String sha, String title, String date, String digest, int number, long artifactId, long size) {
            this.sha=sha; this.title=title; this.date=date; this.digest=digest;
            this.number=number; this.artifactId=artifactId; this.size=size;
        }
        boolean isCurrent() {
            return number<=BuildConfig.VERSION_CODE;
        }
    }

    /** Verify the exact Actions API permission needed by private-repository updates. */
    static void verifyAccess(String token) throws Exception {
        if (token == null || token.trim().isEmpty())
            throw new IOException("访问令牌为空");
        if(latestRelease(token)!=null)return;
        JSONObject result=json(API + "/actions/workflows/android.yml/runs?branch=main&per_page=1",token);
        if (result.optJSONArray("workflow_runs") == null)
            throw new IOException("连接成功，但没有收到 GitHub Actions 构建列表");
    }

    static Build latest(String token) throws Exception {
        Build release=latestRelease(token);
        if(release!=null)return release;
        JSONObject root = json(API + "/actions/workflows/android.yml/runs?branch=main&status=success&per_page=5", token);
        JSONArray runs = root.optJSONArray("workflow_runs");
        if (runs == null) throw new IOException("GitHub 未返回构建记录");
        for (int i=0;i<runs.length();i++) {
            JSONObject run = runs.getJSONObject(i);
            if (!"success".equals(run.optString("conclusion"))) continue;
            if (!"push".equals(run.optString("event")) && !"workflow_dispatch".equals(run.optString("event"))) continue;
            long id = run.getLong("id");
            JSONObject assets = json(API + "/actions/runs/" + id + "/artifacts?per_page=20", token);
            JSONArray artifacts = assets.optJSONArray("artifacts");
            if (artifacts == null) continue;
            for (int j=0;j<artifacts.length();j++) {
                JSONObject a = artifacts.getJSONObject(j);
                if (!"NoteLight-debug-apk".equals(a.optString("name")) || a.optBoolean("expired")) continue;
                JSONObject commit = run.optJSONObject("head_commit");
                return new Build(run.getString("head_sha"),
                        commit==null ? run.optString("display_title") : commit.optString("message").split("\\n",2)[0],
                        run.optString("created_at"), a.optString("digest"),run.optInt("run_number"),
                        a.getLong("id"), a.optLong("size_in_bytes"));
            }
        }
        throw new IOException("暂无可下载的成功构建，请先检查 GitHub Actions");
    }

    static File download(Context context, String token, Build build, Progress progress) throws Exception {
        if(build.manifest!=null)return downloadRelease(context,token,build,progress);
        File dir = new File(context.getCacheDir(), "updater");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法创建下载目录");
        File zip = new File(dir, "notelight-update.zip");
        File apk = new File(dir, "app-debug.apk");
        if (zip.exists()) zip.delete();
        if (apk.exists()) apk.delete();
        try {
            HttpURLConnection connection = connect(API + "/actions/artifacts/" + build.artifactId + "/zip",token);
            long total = connection.getContentLengthLong();
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            long bytes = 0;
            try (InputStream input = new DigestInputStream(new BufferedInputStream(connection.getInputStream()),hash);
                 FileOutputStream output = new FileOutputStream(zip)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n=input.read(buf))!=-1) {
                    bytes+=n;
                    if (bytes>MAX_ARCHIVE) throw new IOException("下载包超过安全大小限制");
                    output.write(buf,0,n);
                    progress.onBytes("完整 APK（Actions ZIP）",bytes,total>0?total:build.size);
                }
            } finally { connection.disconnect(); }
            if (build.digest.startsWith("sha256:")) {
                String got = toHex(hash.digest());
                if (!got.equalsIgnoreCase(build.digest.substring(7)))
                    throw new IOException("下载文件校验失败，请重试");
            }
            boolean found=false;
            try (ZipInputStream zin = new ZipInputStream(new FileInputStream(zip))) {
                ZipEntry entry;
                while ((entry=zin.getNextEntry())!=null) {
                    if (entry.isDirectory() || !"app-debug.apk".equals(entry.getName())) { zin.closeEntry(); continue; }
                    if (found) throw new IOException("APK 文件数量异常");
                    found=true;
                    try (FileOutputStream out=new FileOutputStream(apk)) {
                        long count=0;
                        byte[] buf=new byte[32768];
                        int n;
                        while ((n=zin.read(buf))!=-1) {
                            count+=n;
                            if(count>MAX_APK)throw new IOException("APK 文件过大");
                            out.write(buf,0,n);
                        }
                    }
                    zin.closeEntry();
                }
            }
            if (!found || !apk.isFile() || apk.length()<1000) throw new IOException("构建包中没有有效的 APK");
            verifyApk(context,apk,Math.max(4,build.number));
            return apk;
        } catch (Exception e) {
            apk.delete();
            throw e;
        } finally { zip.delete(); }
    }

    // Release contents access is optional for existing Actions-only credentials.
    // An invalid manifest never silently downgrades to an unverified release asset.
    private static Build latestRelease(String token)throws Exception{
        JSONObject release;
        try{release=json(API+"/releases/latest",token);}
        catch(IOException e){
            String m=e.getMessage()==null?"":e.getMessage();
            if(m.contains("HTTP 404")||m.contains("权限不足（HTTP 403"))return null;
            throw e;
        }
        String tag=release.optString("tag_name");
        if(!tag.matches("build-[0-9]+"))return null;
        JSONObject index=asset(release,"NoteLight-updates.json");
        if(index==null)return null; // Older published releases predate delta support.
        int code=Integer.parseInt(tag.substring(6));
        HttpURLConnection c=connect(API+"/releases/assets/"+index.getLong("id"),token,true);
        byte[] raw;
        try(InputStream in=c.getInputStream();java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1){if(out.size()+n>1000000)throw new IOException("更新索引过大");out.write(buf,0,n);}
            raw=out.toByteArray();
        }finally{c.disconnect();}
        String digest=index.optString("digest");
        if(raw.length!=index.getLong("size")||
           (digest.startsWith("sha256:")&&!digest.substring(7).equalsIgnoreCase(toHex(MessageDigest.getInstance("SHA-256").digest(raw)))))
            throw new IOException("更新索引校验失败");
        JSONObject m=new JSONObject(new String(raw,java.nio.charset.StandardCharsets.UTF_8));
        if(m.getInt("schema")!=1||m.getInt("target_version_code")!=code||!"NoteLight.apk".equals(m.getString("apk_asset")))
            throw new IOException("更新索引版本或协议不匹配");
        long size=m.getLong("target_size");
        if(size<=0||size>MAX_APK||!validHash(m.getString("target_sha256")))throw new IOException("APK 索引非法");
        Build b=new Build("",tag,release.optString("published_at"),m.getString("target_sha256"),code,0,size);
        b.release=release;b.manifest=m;
        return b;
    }

    private static boolean validHash(String s){return s.matches("[a-f0-9]{64}");}
    private static JSONObject asset(JSONObject release,String name)throws Exception{
        JSONArray assets=release.getJSONArray("assets");
        for(int i=0;i<assets.length();i++){
            JSONObject a=assets.getJSONObject(i);
            if(name.equals(a.getString("name")))return a;
        }
        return null;
    }
    private static void fetchReleaseAsset(String token,JSONObject release,String name,File file,long size,String hash,Progress progress,String method)throws Exception{
        if(size<=0||size>MAX_APK||!validHash(hash))throw new IOException("资产大小或哈希非法");
        JSONObject a=asset(release,name);
        if(a==null||a.getLong("size")!=size)throw new IOException("Release 资产大小不匹配");
        String digest=a.optString("digest");
        if(digest.startsWith("sha256:")&&!digest.substring(7).equalsIgnoreCase(hash))throw new IOException("Release 资产哈希不匹配");
        progress.onBytes(method,0,size);
        HttpURLConnection c=connect(API+"/releases/assets/"+a.getLong("id"),token,true);
        try{
            if(c.getContentType()!=null&&c.getContentType().contains("application/json"))throw new IOException("GitHub 返回资产元数据而非文件");
            try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(file)){
                byte[] buf=new byte[65536];long count=0;int n;
                while((n=in.read(buf))!=-1){
                    count+=n;if(count>size)throw new IOException("下载超过索引大小");
                    out.write(buf,0,n);progress.onBytes(method,count,size);
                }
                out.getFD().sync();
                if(count!=size)throw new IOException("下载提前中断");
            }
        }finally{c.disconnect();}
        if(!ApkDeltaPatch.sha256(file).equals(hash))throw new IOException("资产 SHA256 校验失败");
    }
    private static File downloadRelease(Context context,String token,Build build,Progress progress)throws Exception{
        File dir=new File(context.getCacheDir(),"updater");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("无法创建下载目录");
        File apk=new File(dir,"app-debug.apk"),patch=new File(dir,"update.btpatch");
        apk.delete();patch.delete();
        JSONObject m=build.manifest;
        String hash=m.getString("target_sha256");long size=m.getLong("target_size");
        try{
            File old=new File(context.getApplicationInfo().sourceDir);
            String oldHash=ApkDeltaPatch.sha256(old);
            boolean patched=false;
            JSONArray entries=m.getJSONArray("patches");
            for(int i=0;i<entries.length();i++){
                JSONObject p=entries.getJSONObject(i);
                if(p.getInt("from_version_code")!=BuildConfig.VERSION_CODE||!oldHash.equals(p.getString("from_sha256")))continue;
                long bytes=p.getLong("bytes");
                if(bytes<=0||bytes>=size)continue;
                try{
                    fetchReleaseAsset(token,build.release,p.getString("asset"),patch,bytes,p.getString("patch_sha256"),progress,"差分包");
                    ApkDeltaPatch.apply(old,patch,apk);
                    if(apk.length()!=size||!hash.equals(ApkDeltaPatch.sha256(apk)))throw new IOException("差分还原失败");
                    patched=true;
                }catch(Exception e){apk.delete();}
                finally{patch.delete();}
                break;
            }
            if(!patched)fetchReleaseAsset(token,build.release,"NoteLight.apk",apk,size,hash,progress,"完整 APK");
            verifyApk(context,apk,build.number);
            return apk;
        }catch(Exception e){apk.delete();throw e;}finally{patch.delete();}
    }
    @SuppressWarnings("deprecation")
    private static long version(PackageInfo info){
        return android.os.Build.VERSION.SDK_INT>=28?info.getLongVersionCode():info.versionCode;
    }
    @SuppressWarnings("deprecation")
    private static void verifyApk(Context context,File apk,int expected)throws Exception{
        PackageManager pm=context.getPackageManager();
        PackageInfo target=pm.getPackageArchiveInfo(apk.getAbsolutePath(),PackageManager.GET_SIGNATURES);
        PackageInfo installed=pm.getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNATURES);
        if(target==null||!context.getPackageName().equals(target.packageName)||
            version(target)!=expected||version(target)<=version(installed))
            throw new IOException("包名或版本不匹配，拒绝安装");
        if(target.signatures==null||installed.signatures==null||target.signatures.length!=1||
            installed.signatures.length!=1||!target.signatures[0].equals(installed.signatures[0]))
            throw new IOException("签名证书与已安装 APP 不匹配，拒绝安装");
    }

    private static JSONObject json(String url, String token) throws Exception {
        HttpURLConnection c=connect(url,token);
        try (InputStream input=c.getInputStream()) {
            byte[] buf=new byte[8192];
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            int n;
            while ((n=input.read(buf))!=-1) {
                if(out.size()+n>3*1024*1024)throw new IOException("响应过大");
                out.write(buf,0,n);
            }
            return new JSONObject(out.toString("UTF-8"));
        } finally { c.disconnect(); }
    }

    private static HttpURLConnection connect(String url, String token) throws IOException {return connect(url,token,false);}
    private static HttpURLConnection connect(String url,String token,boolean releaseBinary) throws IOException {
        String current=url;
        for(int redirect=0;redirect<5;redirect++) {
            URL target=new URL(current);
            if(!"https".equalsIgnoreCase(target.getProtocol())) throw new IOException("仅允许 HTTPS 更新连接");
            HttpURLConnection c=(HttpURLConnection)target.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(14000);
            c.setReadTimeout(45000);
            // GitHub Actions /artifacts/{id}/zip is a REST endpoint, NOT a raw file.
            // An application/octet-stream Accept header makes GitHub return HTTP 415.
            // Its 302 redirect points to a signed CDN URL, which must not receive the PAT.
            c.setRequestProperty("Accept",UpdateRequestPolicy.accept(target,releaseBinary));
            c.setRequestProperty("User-Agent","NoteLight-Android-Updater");
            if (UpdateRequestPolicy.isGitHubApi(target))
                c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");
            if (UpdateRequestPolicy.sendCredential(target,redirect) && !token.isEmpty())
                c.setRequestProperty("Authorization","Bearer "+token);
            int status=c.getResponseCode();
            if(status==301||status==302||status==303||status==307||status==308) {
                String next=c.getHeaderField("Location");
                c.disconnect();
                if(next==null)throw new IOException("下载重定向缺少地址");
                current=new URL(target,next).toExternalForm();
                continue;
            }
            if (status < 200 || status >= 300) {
                String stage = target.getPath().contains("/zip") ? "下载安装包"
                        : target.getPath().contains("/artifacts") ? "读取安装包信息"
                        : target.getPath().contains("/actions") ? "读取构建记录" : "连接 GitHub";
                String message;
                if (status == 401) {
                    message="令牌无效或已过期（HTTP 401，"+stage+"）。请创建新令牌";
                } else if (status == 403 && "0".equals(c.getHeaderField("X-RateLimit-Remaining"))) {
                    message="GitHub 请求次数达到限制（HTTP 403），请稍后重试";
                } else if (status == 403) {
                    message="权限不足（HTTP 403，"+stage+"）。请检查私有仓库的 Actions 只读授权";
                } else if (status == 404) {
                    message="无法访问资源（HTTP 404，"+stage+"）。私有仓库未授权、构建产物过期或链接无效";
                } else if (status == 415) {
                    message="接口媒体类型不匹配（HTTP 415，"+stage+"）。请安装修复版本后重试";
                } else if (status == 429) {
                    message="GitHub 请求限流（HTTP 429），请稍后重试";
                } else {
                    message="请求失败（HTTP "+status+"，"+stage+"）";
                }
                c.disconnect();
                throw new IOException(message);
            }
            return c;
        }
        throw new IOException("下载重定向次数过多");
    }

    private static String toHex(byte[] hash) {
        StringBuilder out=new StringBuilder(hash.length*2);
        for(byte b:hash)out.append(String.format(Locale.US,"%02x",b&0xff));
        return out.toString();
    }
}
