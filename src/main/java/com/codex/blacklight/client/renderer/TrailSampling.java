package com.codex.blacklight.client.renderer;

/** Fixed-time ribbon knots and an independently updated leading edge. No per-frame node allocation. */
final class TrailSampling {
    static final int CAPACITY=36;
    static final class Node {
        double time,x,y,z,sx,sz;
        float intensity,life;
        void set(double time,double x,double y,double z,double sx,double sz,float intensity,float life){
            this.time=time;this.x=x;this.y=y;this.z=z;this.sx=sx;this.sz=sz;
            this.intensity=intensity;this.life=life;
        }
    }
    private final Node[] history=new Node[CAPACITY];
    private final Node head=new Node();
    private int start,count;
    private double rawX,rawY,rawZ;
    private boolean active;
    TrailSampling(){
        for(int i=0;i<CAPACITY;i++)history[i]=new Node();
    }
    static double time(long tick,float partial){return (double)tick+partial;}
    static double detail(double distanceSq){
        double t=Math.min(1,Math.max(0,(Math.sqrt(distanceSq)-20)/24));
        return 1-t*t*(3-2*t);
    }
    int size(){return !active?0:count+(head.time-get(count-1).time>1.e-5?1:0);}
    Node get(int i){return i==count?head:history[(start+i)%CAPACITY];}
    private Node add(){
        if(count==CAPACITY){start=(start+1)%CAPACITY;count--;}
        return history[(start+count++)%CAPACITY];
    }
    void trim(double now){
        if(!active)return;
        if(now<head.time || now-head.time>head.life){active=false;count=0;return;}
        while(count>1 && now-get(1).time>get(1).life){start=(start+1)%CAPACITY;count--;}
    }
    void sample(double now,double x,double y,double z,double sx,double sz,float strength,float life,
                boolean damp,boolean distant){
        double dt=now-head.time;
        double dx=x-rawX,dy=y-rawY,dz=z-rawZ;
        if(!active || dt<0 || dt>1.5 || dx*dx+dy*dy+dz*dz>25 || sx*head.sx+sz*head.sz<-.2){
            count=0;start=0;active=true;
            add().set(now,x,y,z,sx,sz,strength,life);
        }else{
            if(dt<1.e-6)return;
        }
        rawX=x;rawY=y;rawZ=z;
        if(count>0 && get(count-1).time<now){
            if(damp){
                // Exact first-order response to a linearly moving shoulder.
                double decay=Math.exp(-4*dt);
                double lag=(1-decay)/(4*dt)-decay;
                x+=(head.x-x)*decay-dx*lag;
                y+=(head.y-y)*decay-dy*lag;
                z+=(head.z-z)*decay-dz*lag;
            }
            double step=distant?.40:.20;
            for(double t=get(count-1).time+step;t<=now;t+=step){
                if(t<=head.time)continue;
                double u=(t-head.time)/dt;
                double ax=head.sx+(sx-head.sx)*u,az=head.sz+(sz-head.sz)*u;
                double inv=1/Math.max(1.e-6,Math.hypot(ax,az));
                add().set(t,head.x+(x-head.x)*u,head.y+(y-head.y)*u,head.z+(z-head.z)*u,
                        ax*inv,az*inv,(float)(head.intensity+(strength-head.intensity)*u),life);
            }
        }
        head.set(now,x,y,z,sx,sz,strength,life);
    }
}
