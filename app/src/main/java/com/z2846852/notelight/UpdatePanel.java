package com.z2846852.notelight;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.FileProvider;

import java.io.File;
import java.util.Locale;

/** Fully Chinese, user-initiated update centre with install approval handled by Android. */
final class UpdatePanel {
    private static final int BG = 0xFF101B30, INK = 0xFFE7F3FF, MUTED=0xFF9CAFCB;
    private final Activity activity;
    private final SecureTokenStore tokenStore;
    private AlertDialog dialog;
    private TextView status, description;
    private Button checkButton;
    private ProgressBar progress;
    private UpdateClient.Build newest;
    private File pendingApk;
    private boolean busy;
    private boolean waitingPermission;

    UpdatePanel(Activity activity) {
        this.activity=activity;
        this.tokenStore=new SecureTokenStore(activity);
    }

    void show() {
        if(dialog!=null && dialog.isShowing())return;
        LinearLayout content=new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(22);
        content.setPadding(pad,dp(18),pad,dp(20));
        content.setBackground(roundRect(BG,22));
        TextView title=text("检查更新",23,INK,true);
        content.addView(title);
        TextView subtitle=text("音阶光域 · 版本 "+BuildConfig.VERSION_NAME+"（"+BuildConfig.VERSION_CODE+"）",13,MUTED,false);
        subtitle.setPadding(0,dp(4),0,dp(13));
        content.addView(subtitle);
        description=text("从 GitHub 自动构建获取最新完整 APK；支持跳过中间版本直接升级。",13,MUTED,false);
        description.setLineSpacing(dp(2),1f);
        content.addView(description);
        status=text(tokenStore.read().isEmpty()?
                "当前仓库为私有仓库，请先设置只读访问令牌。":"本机已保存令牌，尚未验证是否仍然有效。",13,0xFF9DE4EE,false);
        status.setPadding(0,dp(15),0,dp(8));
        content.addView(status);
        progress=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);progress.setVisibility(View.GONE);
        content.addView(progress,new LinearLayout.LayoutParams(-1,dp(6)));
        checkButton=button("检查更新",true);
        content.addView(checkButton,marginTop(10));
        checkButton.setOnClickListener(v->{if(!busy){if(newest!=null&&!newest.isCurrent())download();else check();}});
        Button tokenButton=button("设置 / 更换访问令牌",false);
        content.addView(tokenButton,marginTop(8));
        tokenButton.setOnClickListener(v->editToken());
        Button website=button("查看 GitHub 构建记录",false);
        content.addView(website,marginTop(8));
        website.setOnClickListener(v->activity.startActivity(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://github.com/z2846852/mid/actions/workflows/android.yml"))));
        TextView footer=text("首次从旧版迁移可能需先卸载旧版。以后使用固定测试签名，可直接覆盖更新。",11,MUTED,false);
        footer.setPadding(0,dp(11),0,0);
        content.addView(footer);

        ScrollView scroll=new ScrollView(activity);
        scroll.setFillViewport(false);
        scroll.addView(content);
        dialog=new AlertDialog.Builder(activity).setView(scroll)
                .setNegativeButton("关闭",(d,w)->{})
                .create();
        dialog.setOnDismissListener(d->{if(!busy)dialog=null;});
        dialog.show();
        if(dialog.getWindow()!=null){
            int width=Math.min(activity.getResources().getDisplayMetrics().widthPixels-dp(28),dp(560));
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(width,WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private void editToken() {
        EditText input=new EditText(activity);
        input.setTextColor(INK); input.setHintTextColor(MUTED);
        input.setSingleLine(true);
        input.setHint("github_pat_…");
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout box=new LinearLayout(activity);
        box.setPadding(dp(18),dp(8),dp(18),0);box.setOrientation(LinearLayout.VERTICAL);
        TextView tip=text("只授权 z2846852/mid，仓库权限选择 Actions：Read-only（只读）。令牌仅在本机加密保存。",13,INK,false);
        box.addView(tip);
        box.addView(input,marginTop(10));
        TextView authTip=text("保存前将直接测试 GitHub Actions 权限。令牌不会出现在日志或错误信息中。",12,MUTED,false);
        box.addView(authTip,marginTop(8));
        AlertDialog edit=new AlertDialog.Builder(activity).setTitle("设置 GitHub 访问令牌")
                .setView(box).setPositiveButton("保存并检查",null)
                .setNeutralButton("清除已保存令牌",(d,w)->{
                    tokenStore.clear();newest=null;
                    status.setText("已清除访问令牌。私有仓库需要令牌才能检查更新。");
                    checkButton.setText("检查更新");
                })
                .setNegativeButton("取消",null).create();
        edit.setOnShowListener(d->edit.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String token=input.getText().toString().trim();
            if(!token.startsWith("github_pat_") && !token.startsWith("ghp_")){
                input.setError("请粘贴 GitHub 个人访问令牌");return;
            }
            Button confirm=edit.getButton(AlertDialog.BUTTON_POSITIVE);
            confirm.setEnabled(false);
            authTip.setText("正在实际验证私有仓库 Actions 读取权限…");
            new Thread(()->{
                try {
                    UpdateClient.verifyAccess(token);
                    tokenStore.save(token);
                    activity.runOnUiThread(()->{
                        newest=null;
                        edit.dismiss();
                        status.setText("访问令牌验证成功，正在检查最新版本…");
                        check();
                    });
                } catch(Exception ex) {
                    activity.runOnUiThread(()->{
                        confirm.setEnabled(true);
                        authTip.setText("验证失败：" + ex.getMessage());
                        authTip.setTextColor(0xFFFFA5A5);
                    });
                }
            },"NoteLight-TokenVerify").start();
        }));
        edit.show();
    }

    private void check(){
        String token=tokenStore.read();
        if(token.isEmpty()) {editToken();return;}
        busy=true;newest=null;
        checkButton.setEnabled(false);checkButton.setText("正在检查…");
        status.setText("正在获取最新成功构建…");
        progress.setVisibility(View.VISIBLE);progress.setIndeterminate(true);
        new Thread(()->{
            try {
                UpdateClient.Build build=UpdateClient.latest(token);
                activity.runOnUiThread(()->{
                    newest=build;busy=false;progress.setVisibility(View.GONE);
                    checkButton.setEnabled(true);
                    if(build.isCurrent()){
                        status.setText("权限验证通过 · 已是最新版本 · 构建 #"+build.number);
                        checkButton.setText("重新检查");
                    }else{
                        status.setText("权限验证通过 · 发现新构建 #"+build.number+" · "+build.sha.substring(0,7));
                        description.setText("更新内容："+build.title+"\n\n点击下方按钮下载完整 APK。安装前会由 Android 系统再次确认。");
                        checkButton.setText("下载并安装更新");
                    }
                });
            }catch(Exception e){activity.runOnUiThread(()->failure(e));}
        },"NoteLight-UpdateCheck").start();
    }

    private void download() {
        String token=tokenStore.read();
        if(token.isEmpty()) {editToken();return;}
        final UpdateClient.Build target=newest;
        if(target==null)return;
        busy=true;checkButton.setEnabled(false);checkButton.setText("正在下载…");
        progress.setVisibility(View.VISIBLE);progress.setIndeterminate(true);
        status.setText("正在下载并校验安装包…");
        new Thread(()->{
            try{
                File apk=UpdateClient.download(activity,token,target,(n,total)->activity.runOnUiThread(()->{
                    if(total>0){
                        progress.setIndeterminate(false);
                        progress.setProgress((int)Math.min(1000,n*1000/total));
                        status.setText(String.format(Locale.CHINA,"下载中 %.1f / %.1f MB",n/1048576.0,total/1048576.0));
                    }
                }));
                activity.runOnUiThread(()->{
                    pendingApk=apk;busy=false;progress.setVisibility(View.GONE);
                    status.setText("已下载并校验，准备调用系统安装界面。");
                    checkButton.setEnabled(true);checkButton.setText("安装下载的 APK");
                    checkButton.setOnClickListener(v->installPending());
                    installPending();
                });
            }catch(Exception e){activity.runOnUiThread(()->failure(e));}
        },"NoteLight-UpdateDownload").start();
    }

    void resumePendingInstall(){
        // Returning from the Android "allow from this source" screen.
        if(waitingPermission && pendingApk!=null && activity.getPackageManager().canRequestPackageInstalls())
            installPending();
    }

    private void installPending(){
        if(pendingApk==null||!pendingApk.isFile()){
            status.setText("安装包不存在，请重新下载");return;
        }
        if(!activity.getPackageManager().canRequestPackageInstalls()){
            waitingPermission=true;
            status.setText("请在系统设置中允许本应用安装更新，然后返回此页面。");
            try{
                Intent settings=new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"+activity.getPackageName()));
                activity.startActivity(settings);
            }catch(Exception e){status.setText("无法打开安装授权设置："+e.getMessage());}
            return;
        }
        waitingPermission=false;
        try{
            Uri uri=FileProvider.getUriForFile(activity,activity.getPackageName()+".updates",pendingApk);
            Intent intent=new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri,"application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(intent);
        }catch(Exception e){status.setText("无法启动系统安装器："+e.getMessage());}
    }

    private void failure(Exception e){
        busy=false;newest=null;
        progress.setVisibility(View.GONE);
        checkButton.setEnabled(true);checkButton.setText("重试检查");
        status.setText("检查 / 下载失败：" + e.getMessage()
                + "\n如需排查，请只提供这段错误文字，不要发送令牌。");
    }

    private TextView text(String content,int size,int color,boolean bold){
        TextView t=new TextView(activity);t.setText(content);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);return t;
    }
    private Button button(String title,boolean primary){
        Button b=new Button(activity);b.setText(title);b.setAllCaps(false);b.setTextSize(13);
        b.setTextColor(primary?Color.BLACK:INK);
        b.setBackground(roundRect(primary?0xFF76DCEA:0xFF253751,13));
        b.setMinHeight(dp(45));return b;
    }
    private GradientDrawable roundRect(int color,int radius){
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;
    }
    private LinearLayout.LayoutParams marginTop(int value){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(45));lp.topMargin=dp(value);return lp;
    }
    private int dp(float n){return (int)(n*activity.getResources().getDisplayMetrics().density+.5f);}
}
