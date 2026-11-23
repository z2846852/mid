package com.z2846852.notelight;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** GPU visual stage for the three premium visual themes. No audio capture on render thread. */
final class ShaderStageView extends GLSurfaceView implements GLSurfaceView.Renderer {
    private static final String TAG = "NoteLight-GPU";
    private static final float[] QUAD = {-1f,-1f, 1f,-1f, -1f,1f, 1f,1f};
    private static final String VERTEX =
            "attribute vec2 aPosition; varying vec2 vUv; void main() {"
            + "vUv = aPosition * 0.5 + 0.5; gl_Position = vec4(aPosition,0.,1.); }";

    private static final String FRAGMENT = """
            precision highp float;
            varying vec2 vUv;
            uniform vec2 uResolution;
            uniform float uTime;
            uniform float uEnergy;
            uniform int uScene;
            uniform vec3 uNotes[6];

            float gauss(float x, float sharp) { return exp(-x*x*sharp); }
            vec3 palette(float t) {
                return mix(vec3(0.10,0.65,0.79),vec3(0.72,0.32,0.98),clamp(t,0.0,1.0));
            }
            float noise2(vec2 p) {
                return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453);
            }
            void main() {
                vec2 uv = vUv;
                float asp = uResolution.x / max(1.0,uResolution.y);
                vec2 p = (uv - vec2(0.5)) * vec2(asp,1.0);
                float t = uTime;
                float e = clamp(uEnergy,0.0,3.0);
                vec3 col = mix(vec3(0.002,0.005,0.018),vec3(0.018,0.025,0.068),uv.y);
                float ambient = 0.5 + 0.5*sin(t*0.13);
                col += vec3(0.025,0.014,0.045) * gauss(length(p-vec2(0.2,0.03)),1.5)*ambient;

                if (uScene == 0) {
                    // Layered iridescent light curtains: music shapes their curvature.
                    for (int k=0;k<8;k++) {
                        float layer=float(k);
                        float x=uv.x;
                        float phase=t*(0.21+layer*0.035)+layer*1.13;
                        float ridge=0.23+layer*0.071
                            +0.085*sin(x*(5.4+layer*0.31)+phase)
                            +0.035*sin(x*13.7-phase*0.83);
                        for(int j=0;j<6;j++) {
                            vec3 n=uNotes[j];
                            float d=(x-n.x);
                            ridge+=n.y*0.062*exp(-d*d*76.0)*sin(phase+n.z*5.5);
                        }
                        float d=uv.y-ridge;
                        float beam=gauss(d,2500.0);
                        float halo=gauss(d,65.0);
                        float tint=clamp(layer/7.0*0.8+0.18*sin(x*2.2+t*0.12),0.0,1.0);
                        vec3 ink=palette(tint);
                        col+=ink*(0.24*beam+0.028*halo)*(0.65+e*0.16);
                        col+=vec3(0.63,0.90,1.0)*beam*0.12;
                    }
                    for(int j=0;j<6;j++) {
                        vec3 n=uNotes[j];
                        float dx=uv.x-n.x;
                        float vertical=gauss(dx,1700.0) * (0.22+0.78*gauss((uv.y-0.55),2.0));
                        col+=palette(n.z)*(vertical*0.11*n.y);
                    }
                } else if (uScene == 1) {
                    // Subtle resonant glass rings, each pitch with its own center.
                    float r=length(p);
                    float net=sin(r*35.0-t*0.8);
                    col += vec3(0.035,0.07,0.14)*gauss(net,24.0)*gauss(r,1.8);
                    for(int j=0;j<6;j++) {
                        vec3 n=uNotes[j];
                        vec2 center=vec2((n.x-0.5)*asp*0.82, (n.z-0.5)*0.29);
                        vec2 q=p-center;
                        float rad=length(q);
                        float osc=rad*25.0-t*(0.52+0.14*n.z);
                        float rings=pow(0.5+0.5*cos(osc),18.0);
                        float spatial=exp(-rad*3.5);
                        float core=gauss(rad,190.0);
                        vec3 ink=palette(n.z);
                        col+=ink*(rings*spatial*0.18+core*0.52)*n.y;
                        col+=vec3(0.78,0.93,1.0)*core*0.24*n.y;
                    }
                    float horizon=gauss(uv.y-0.50,700.0);
                    col+=vec3(0.07,0.12,0.25)*horizon*(0.3+e*0.21);
                } else {
                    // Sculptural ribbons and luminous interference threads.
                    float warp=0.08*sin(p.x*3.9+t*0.35)
                        +0.045*sin(p.x*10.4-t*0.23);
                    for(int j=0;j<6;j++) {
                        vec3 n=uNotes[j];
                        warp+=n.y*0.045*cos((p.x-(n.x-.5)*asp)*8.0+t*0.28);
                    }
                    vec2 q=vec2(p.x+warp,p.y);
                    float ang=atan(q.y,q.x);
                    float rad=length(q);
                    for(int k=0;k<10;k++) {
                        float f=float(k);
                        float thread=0.13+f*0.036+
                            0.043*sin(ang*(3.1+f*0.15)+t*(0.33+f*0.015)+f*0.6);
                        float dist=rad-thread;
                        float neon=gauss(dist,3400.0);
                        float fog=gauss(dist,130.0);
                        vec3 ink=palette(mod(f*0.113+0.1*sin(t*0.11),1.0));
                        col+=ink*(neon*0.17+fog*0.013)*(0.7+e*0.15);
                    }
                    for(int j=0;j<6;j++) {
                        vec3 n=uNotes[j];
                        float a=n.x*6.28318+t*0.19;
                        vec2 center=vec2(cos(a)*(.11+n.z*.21),sin(a)*(.09+n.z*.16));
                        float shine=gauss(length(p-center),250.0);
                        col+=palette(n.z)*shine*0.25*n.y;
                    }
                }
                float vignette=1.0-smoothstep(0.5,1.22,length(p*vec2(0.86,1.35)));
                col*=vignette;
                float grain=(noise2(gl_FragCoord.xy+floor(t*12.0))-0.5)*0.012;
                col+=grain;
                col=1.0-exp(-max(col,vec3(0.0))*1.35);
                gl_FragColor=vec4(pow(col,vec3(0.89)),1.0);
            }
            """;

    private final FloatBuffer positions;
    private final float[] notePower = new float[88];
    private final float[] uniforms = new float[18];
    private int currentScene = 0;
    private int program = 0, attr, resolution, time, energy, scene, notes;
    private long startMs = SystemClock.uptimeMillis();
    private long lastFrameMs = startMs;
    private int width = 1, height = 1;
    private float smoothedEnergy = 0;

    ShaderStageView(Context context) {
        super(context);
        setEGLContextClientVersion(2);
        positions = ByteBuffer.allocateDirect(QUAD.length*4).order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        positions.put(QUAD).position(0);
        setRenderer(this);
        setRenderMode(RENDERMODE_CONTINUOUSLY);
        setClickable(false);
        setFocusable(false);
        setVisibility(View.GONE);
    }

    synchronized void onNotes(PitchAnalyzer.Result detected) {
        for(int i=0;i<detected.notes.length;i++) {
            int index=detected.notes[i]-21;
            if(index>=0 && index<notePower.length) {
                notePower[index]=Math.max(notePower[index],Math.min(1f,detected.strengths[i]));
            }
        }
    }

    void showScene(int id) {
        if(id>=11 && id<=13) {
            currentScene=id-11;
            setVisibility(View.VISIBLE);
        } else {
            setVisibility(View.GONE);
        }
    }

    @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        int v=compile(GLES20.GL_VERTEX_SHADER,VERTEX), f=compile(GLES20.GL_FRAGMENT_SHADER,FRAGMENT);
        if(v==0 || f==0) { Log.e(TAG,"shader compilation failed"); return; }
        program=GLES20.glCreateProgram();
        GLES20.glAttachShader(program,v);
        GLES20.glAttachShader(program,f);
        GLES20.glLinkProgram(program);
        int[] linked={0};
        GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,linked,0);
        if(linked[0]==0){ Log.e(TAG,GLES20.glGetProgramInfoLog(program));program=0;return; }
        GLES20.glDeleteShader(v);GLES20.glDeleteShader(f);
        attr=GLES20.glGetAttribLocation(program,"aPosition");
        resolution=GLES20.glGetUniformLocation(program,"uResolution");
        time=GLES20.glGetUniformLocation(program,"uTime");
        energy=GLES20.glGetUniformLocation(program,"uEnergy");
        scene=GLES20.glGetUniformLocation(program,"uScene");
        notes=GLES20.glGetUniformLocation(program,"uNotes[0]");
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    private int compile(int type,String source) {
        int id=GLES20.glCreateShader(type);
        GLES20.glShaderSource(id,source);
        GLES20.glCompileShader(id);
        int[] ok={0};GLES20.glGetShaderiv(id,GLES20.GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0) {Log.e(TAG,GLES20.glGetShaderInfoLog(id));GLES20.glDeleteShader(id);return 0;}
        return id;
    }

    @Override public void onSurfaceChanged(GL10 gl,int w,int h) {
        width=Math.max(1,w);height=Math.max(1,h);
        GLES20.glViewport(0,0,width,height);
    }

    @Override public void onDrawFrame(GL10 gl) {
        GLES20.glClearColor(0.002f,0.004f,0.016f,1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if(program==0) return;
        long now=SystemClock.uptimeMillis();
        float elapsed=Math.min(0.15f,Math.max(0.005f,(now-lastFrameMs)/1000f));
        lastFrameMs=now;
        float total=0;
        synchronized(this) {
            for(int i=0;i<88;i++) {
                notePower[i]*=(float)Math.pow(0.40,elapsed);
                total+=notePower[i];
            }
            boolean[] used=new boolean[88];
            for(int j=0;j<6;j++) {
                int best=-1;float strongest=0.024f;
                for(int i=0;i<88;i++){
                    if(!used[i] && notePower[i]>strongest){best=i;strongest=notePower[i];}
                }
                if(best>=0) {
                    used[best]=true;
                    uniforms[3*j]=(best+.5f)/88f;
                    uniforms[3*j+1]=strongest;
                    uniforms[3*j+2]=best/87f;
                } else {
                    uniforms[3*j]=0.5f;
                    uniforms[3*j+1]=0f;
                    uniforms[3*j+2]=0.5f;
                }
            }
        }
        float target=Math.min(3f,total);
        smoothedEnergy+= (target-smoothedEnergy)*Math.min(1f,elapsed*8f);
        GLES20.glUseProgram(program);
        GLES20.glUniform2f(resolution,width,height);
        GLES20.glUniform1f(time,(now-startMs)/1000f);
        GLES20.glUniform1f(energy,smoothedEnergy);
        GLES20.glUniform1i(scene,currentScene);
        GLES20.glUniform3fv(notes,6,uniforms,0);
        GLES20.glEnableVertexAttribArray(attr);
        positions.position(0);
        GLES20.glVertexAttribPointer(attr,2,GLES20.GL_FLOAT,false,0,positions);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
        GLES20.glDisableVertexAttribArray(attr);
    }
}
