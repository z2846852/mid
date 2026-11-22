package com.z2846852.notelight;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.ArrayList;
import java.util.Iterator;

/**
 * Audio-to-visual scenes. All effects use note onsets, pitch and energy rather than
 * an unrelated audio volume animation. No external assets, network or GPU libraries.
 * Scene 0..2 are rendered in VisualizerView; this class owns scenes 3..10.
 */
final class StageEffects {
    private static final double TAU = 2 * Math.PI;
    private static final int[] PALETTES = {
            0xFF48ECCB, // 极光
            0xFF5CACFF, // 水纹
            0xFFFF88D1, // 万花镜
            0xFF8C9CFF, // 星环
            0xFFFFC768, // 烟花
            0xFF69E7FF, // 城市
            0xFFAA91FF, // 山峦
            0xFFB6DFFF  // 流星
    };
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final ArrayList<NoteEvent> events = new ArrayList<>();

    private static final class NoteEvent {
        int midi;
        float energy;
        long born;
    }

    void onNote(int midi, float energy, long now) {
        if (midi < 21 || midi > 108) return;
        NoteEvent e = new NoteEvent();
        e.midi = midi;
        e.energy = Math.min(1, Math.max(.18f, energy));
        e.born = now;
        events.add(e);
        if (events.size() > 90) events.remove(0);
    }

    void draw(Canvas canvas, int scene, int w, int h, long now, float[] levels, int[] active) {
        for (Iterator<NoteEvent> it = events.iterator(); it.hasNext();) {
            if (now - it.next().born > 7000L) it.remove();
        }
        switch (scene) {
            case 3: aurora(canvas, w, h, now, levels, active); break;
            case 4: water(canvas, w, h, now); break;
            case 5: kaleidoscope(canvas, w, h, now, active, levels); break;
            case 6: orbit(canvas, w, h, now, active, levels); break;
            case 7: fireworks(canvas, w, h, now); break;
            case 8: skyline(canvas, w, h, now, levels); break;
            case 9: mountains(canvas, w, h, now, levels); break;
            case 10: meteor(canvas, w, h, now); break;
            default: break;
        }
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
    }

    private void aurora(Canvas c, int w, int h, long now, float[] levels, int[] active) {
        double t = now * .00038;
        for (int layer = 7; layer >= 0; layer--) {
            path.reset();
            float y0 = h * (.17f + layer * .069f);
            float strength = 18 + layer * 4;
            for (int i = 0; i <= 80; i++) {
                float x = (i / 80f) * w;
                float a = activityAt(x / w, levels);
                float y = y0 + (float) (Math.sin(i * .10 + t * 2 + layer * .31)
                        * (10 + layer * 4) + Math.cos(i * .045 - t + layer) * 19)
                        - a * strength * 1.6f;
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            int tint = layer % 3 == 0 ? 0xFFAB8DFF : layer % 3 == 1 ? 0xFF53E7C7 : 0xFF57C8FF;
            stroke(c, path, tint, 10 + (7 - layer) * 3, 9 + layer * 1.9f);
            stroke(c, path, tint, 54, 1.7f);
        }
        for (int midi : active) {
            float x = noteX(midi) * w;
            float length = h * (.17f + (midi - 21) / 88f * .28f);
            path.reset();
            path.moveTo(x, h * .8f);
            path.cubicTo(x - w * .01f, h * .57f, x + w * .016f, h * .49f, x, h * .8f - length);
            stroke(c, path, 0xFFC2FFF5, 95, 2.3f);
        }
    }

    private void water(Canvas c, int w, int h, long now) {
        double t = now * .0009;
        float scale = Math.min(w / 1000f, h / 500f);
        for (int band = 0; band < 12; band++) {
            path.reset();
            for (int i = 0; i < 70; i++) {
                float x = i * w / 69f;
                float y = h * (.24f + band * .048f) + (float) Math.sin(x / w * 19 + band * .77 + t) * (4 + band * .45f);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            stroke(c, path, 0xFF3A8FBD, 16 + (band % 4) * 7, 1f * scale);
        }
        for (NoteEvent e : events) {
            float age = (now - e.born) / 1000f;
            if (age < 0 || age > 3.7f) continue;
            float x = noteX(e.midi) * w;
            float y = h * (.37f + (108 - e.midi) / 87f * .27f);
            float fade = (1 - age / 3.7f) * e.energy;
            int tint = mix(0xFF4DD6DD, 0xFF9588FF, (e.midi - 21) / 87f);
            for (int ring = 0; ring < 4; ring++) {
                float r = (age * 80f - ring * 19f) * scale;
                if (r <= 0) continue;
                rect.set(x - r * 1.55f, y - r * .54f, x + r * 1.55f, y + r * .54f);
                paint.setShader(null); paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth((1.2f + 1.5f * fade) * scale);
                paint.setColor(alpha(tint, (int) (175 * fade * (1 - ring * .14f))));
                c.drawOval(rect, paint);
            }
            paint.setStyle(Paint.Style.FILL);
        }
    }

    private void kaleidoscope(Canvas c, int w, int h, long now, int[] active, float[] levels) {
        float cx = w * .51f, cy = h * .47f;
        float base = Math.min(w * .43f, h * .45f);
        float time = now * .00011f;
        int count = 12;
        float a = Math.max(.15f, totalEnergy(levels) / 3f);
        for (int ring = 1; ring <= 5; ring++) {
            path.reset();
            float radius = base * ring / 5.4f * (1 + a * .14f);
            for (int segment = 0; segment <= count * 4; segment++) {
                double angle = segment * TAU / (count * 4) + time * (ring % 2 == 0 ? 1 : -1);
                double ornament = Math.sin(angle * count / 2 + time * 6 + ring) * radius * (.12 + a * .08);
                float r = radius + (float) ornament;
                float x = cx + (float) Math.cos(angle) * r;
                float y = cy + (float) Math.sin(angle) * r * .78f;
                if (segment == 0) path.moveTo(x,y); else path.lineTo(x,y);
            }
            stroke(c, path, ring % 2 == 0 ? 0xFFFF89C1 : 0xFFA58BFF, 62, 1.8f);
            stroke(c, path, 0xFFFFC0E7, 12, 7f);
        }
        for (int i = 0; i < count; i++) {
            double angle = i * TAU / count + time;
            int midi = active.length > 0 ? active[i % active.length] : 48 + (i % 6) * 5;
            float radius = base * (.42f + (midi - 21) / 87f * .44f);
            float x1 = cx + (float) Math.cos(angle) * radius * .25f;
            float y1 = cy + (float) Math.sin(angle) * radius * .25f;
            float x2 = cx + (float) Math.cos(angle + .23f) * radius;
            float y2 = cy + (float) Math.sin(angle + .23f) * radius * .78f;
            path.reset();path.moveTo(x1,y1);path.quadTo(cx + (float)Math.cos(angle) * radius * .8f,
                    cy + (float)Math.sin(angle) * radius * .3f, x2, y2);
            stroke(c,path, i % 2 == 0 ? 0xFFFFB373 : 0xFFDB8CFF, 100 + (int)(a*65), 2.7f);
        }
    }

    private void orbit(Canvas c, int w, int h, long now, int[] active, float[] levels) {
        float cx = w * .50f, cy = h * .46f;
        float maxR = Math.min(w * .40f, h * .44f);
        double t = now * .00038;
        float total = totalEnergy(levels);
        for (int i = 1; i <= 8; i++) {
            float r = maxR * i / 8.5f;
            rect.set(cx-r*1.65f, cy-r*.88f, cx+r*1.65f, cy+r*.88f);
            paint.setShader(null);paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth((i%3==0 ? 2.2f : 1.0f) * w / 1000f);
            paint.setColor(alpha(i%2==0 ? 0xFF73B9FF : 0xFFA8A1FF, 30 + i*5));
            c.drawOval(rect,paint);
        }
        paint.setStyle(Paint.Style.FILL);
        for (NoteEvent e : events) {
            float age = (now - e.born) / 1000f;
            if(age > 5.8f || age < 0)continue;
            float lane = ((e.midi - 21) % 8 + 1) / 8.5f;
            float r = maxR * lane;
            double angle = t * (1.0 + (e.midi%3)*.32) + e.midi * .31;
            float x = cx + (float)Math.cos(angle) * r * 1.65f;
            float y = cy + (float)Math.sin(angle) * r * .88f;
            float fade = (1-age/5.8f) * e.energy;
            int tint = mix(0xFF72FBEE, 0xFFAC89FF, (e.midi-21)/87f);
            dot(c,x,y,7f + 8f*fade,tint,(int)(180*fade));
            paint.setColor(alpha(0xFFE8F8FF,(int)(220*fade)));
            c.drawCircle(x,y,2f+3f*fade,paint);
        }
        dot(c,cx,cy,14 + total * 6,0xFFB5D5FF,88);
    }

    private void fireworks(Canvas c, int w, int h, long now) {
        for (NoteEvent e : events) {
            float age = (now - e.born) / 1000f;
            if(age<0 || age > 3.1f) continue;
            float x = noteX(e.midi)*w;
            float y = h*(.50f - (e.midi-21)/87f*.27f);
            float radius = Math.min(w,h)*(.03f+age*.19f)*e.energy;
            int n = 14 + (e.midi%4)*3;
            float fade = (1-age/3.1f)*e.energy;
            int tint = mix(0xFFFFC368,0xFFFF76C2,(e.midi-21)/87f);
            for(int i=0;i<n;i++) {
                double angle = i*TAU/n + Math.sin(e.midi*1.33)*.19;
                float dx = (float)Math.cos(angle),dy=(float)Math.sin(angle);
                float endX=x+dx*radius, endY=y+dy*radius;
                paint.setShader(null);paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth((1.1f+e.energy*1.3f)*w/1000f);
                paint.setColor(alpha(tint,(int)(220*fade)));
                c.drawLine(x+dx*radius*.72f,y+dy*radius*.72f,endX,endY,paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(alpha(0xFFFFF0D2,(int)(170*fade)));
                c.drawCircle(endX,endY,1.6f+w/1300f*e.energy,paint);
            }
        }
    }

    private void skyline(Canvas c, int w, int h, long now, float[] levels) {
        float floor = h*.80f, horizon = h*.27f, vanish = w*.50f;
        for(int i=0;i<=20;i++) {
            float x=w*i/20f;
            paint.setShader(null);paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(.8f*w/1000f);
            paint.setColor(0x263A99D5);
            c.drawLine(vanish,horizon,x,floor,paint);
        }
        for(int j=0;j<9;j++) {
            float k=j/9f;
            float y=horizon+(floor-horizon)*k*k;
            c.drawLine(w*(.5f-.48f*k),y,w*(.5f+.48f*k),y,paint);
        }
        for(int midi=21;midi<=108;midi++) {
            float strength=levels[midi-21];
            if(strength<.025f)continue;
            float x=noteX(midi)*w;
            float height=h*(.06f+.42f*strength);
            float width=w*.005f*(1+strength);
            int tint=mix(0xFF36DEF5,0xFFFF9FC7,(midi-21)/87f);
            rect.set(x-width,floor-height,x+width,floor);
            paint.setShader(new LinearGradient(x,floor-height,x,floor,
                    new int[]{alpha(tint,210),alpha(tint,18)},null,Shader.TileMode.CLAMP));
            paint.setStyle(Paint.Style.FILL);
            c.drawRoundRect(rect,Math.max(1,w/1200f),Math.max(1,w/1200f),paint);
            paint.setShader(null);
            paint.setColor(alpha(0xFFE4FEFF,210));
            c.drawRect(x-width,floor-height,x+width,floor-height+Math.max(1,h*.004f),paint);
        }
    }

    private void mountains(Canvas c,int w,int h,long now,float[] levels) {
        double t=now*.00016;
        for(int layer=4;layer>=0;layer--) {
            float base=h*(.33f+layer*.12f);
            float amplitude=(.020f+layer*.006f)*h;
            path.reset();
            for(int i=0;i<=115;i++) {
                float u=i/115f;
                float f=activityAt(u,levels);
                float wave=(float)(Math.sin(u*19+t*3+layer)*.48 + Math.cos(u*47-t*2+layer*.9)*.28);
                float y=base+amplitude*wave-h*(.07f+layer*.015f)*f;
                if(i==0)path.moveTo(u*w,y); else path.lineTo(u*w,y);
            }
            int tint=layer%2==0?0xFFBCA1FF:0xFF69C9FF;
            Path boundary=new Path(path);
            boundary.lineTo(w,h);boundary.lineTo(0,h);boundary.close();
            paint.setShader(new LinearGradient(0,base-h*.10f,0,h,
                    new int[]{alpha(tint,28),alpha(tint,4)},null,Shader.TileMode.CLAMP));
            paint.setStyle(Paint.Style.FILL);
            c.drawPath(boundary,paint);
            paint.setShader(null);
            stroke(c,path,tint,130-layer*14,1.8f+layer*.25f);
        }
    }

    private void meteor(Canvas c,int w,int h,long now) {
        for(NoteEvent e:events) {
            float age=(now-e.born)/1000f;
            if(age<0||age>3.4f)continue;
            float x=noteX(e.midi)*w;
            float speed=h*(.24f+.09f*e.energy);
            float y=h*.1f+age*speed;
            float dx=w*.10f*(float)Math.sin(e.midi*1.75);
            float headX=x+dx*(age/3.4f);
            float length=(.045f+e.energy*.11f)*h;
            float fade=(1-age/3.4f)*e.energy;
            int tint=mix(0xFF71D9FF,0xFFCAB1FF,(e.midi-21)/87f);
            path.reset();path.moveTo(headX-dx*.25f,y-length);path.lineTo(headX,y);
            stroke(c,path,tint,(int)(200*fade),3.5f);
            stroke(c,path,0xFFF5FAFF,(int)(220*fade),1.0f);
            dot(c,headX,y,5f+6*fade,tint,(int)(145*fade));
        }
    }

    private static float activityAt(float normalizedX,float[] levels) {
        int center=Math.min(87,Math.max(0,(int)(normalizedX*87)));
        float a=0;
        for(int idx=Math.max(0,center-4);idx<=Math.min(87,center+4);idx++) {
            float dist=Math.abs(idx-center);
            a=Math.max(a,levels[idx]*(1f-dist*.16f));
        }
        return a;
    }
    private static float totalEnergy(float[] levels) {
        float sum=0;
        for(float x:levels) sum+=x;
        return Math.min(5,sum);
    }
    static float noteX(int midi) {
        int white=0;
        for(int k=21;k<midi;k++) if(!black(k)) white++;
        float unit=black(midi)?white:white+.5f;
        return .045f+unit/52f*.91f;
    }
    private static boolean black(int m) {
        int x=Math.floorMod(m,12);
        return x==1||x==3||x==6||x==8||x==10;
    }
    private void stroke(Canvas c,Path path,int tint,int alpha,float width) {
        paint.setShader(null);paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(width);paint.setColor(alpha(tint,alpha));
        c.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);
    }
    private void dot(Canvas c,float x,float y,float r,int tint,int alpha) {
        paint.setShader(null);paint.setStyle(Paint.Style.FILL);
        paint.setColor(alpha(tint,alpha/3));c.drawCircle(x,y,r*2.7f,paint);
        paint.setColor(alpha(tint,alpha));c.drawCircle(x,y,r*.5f,paint);
    }
    private static int alpha(int color,int a) {return (Math.max(0,Math.min(255,a))<<24)|(color&0xFFFFFF);}
    private static int mix(int a,int b,float t) {
        t=Math.max(0,Math.min(1,t));
        return Color.rgb((int)(Color.red(a)*(1-t)+Color.red(b)*t),
                (int)(Color.green(a)*(1-t)+Color.green(b)*t),
                (int)(Color.blue(a)*(1-t)+Color.blue(b)*t));
    }
}
