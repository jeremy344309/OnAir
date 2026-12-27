package com.israeliradio.app.viz

/** The small programs that run on the graphics chip. Lengths are parts of the picture's smaller side; T is time, L M E the low, middle and high sounds. */
internal object Shaders {
    const val SKY_V = "attribute vec4 v;void main(){gl_Position=vec4(v.xy,.9999,1.);}"
    const val FULL_V = "attribute vec4 v;void main(){gl_Position=vec4(v.xy,0.,1.);}"
    const val HEAD = """precision highp float;uniform vec2 R;uniform float T,Z,P,L,M,E;uniform float b[8];uniform vec3 A,B,D;uniform sampler2D C;
float ss(float a,float b,float x){float t=clamp((x-a)/(b-a),0.,1.);return t*t*(3.-2.*t);}
float H(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}float bn(float q){float s=0.;for(int i=0;i<8;i++)s+=b[i]*max(0.,1.-abs(q-float(i)));return s;}"""
    const val FLOW = """float n2(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(H(i),H(i+vec2(1,0)),f.x),mix(H(i+vec2(0,1)),H(i+vec2(1,1)),f.x),f.y);}
float fb(vec2 p){float a=.5,s=0.;for(int i=0;i<4;i++){s+=a*n2(p);p=p*2.03+7.1;a*=.5;}return s;}
void main(){vec2 u=(gl_FragCoord.xy-.5*R)/min(R.x,R.y);float t=T*.16;
vec2 q=vec2(fb(u*1.6+t),fb(u*1.6-t+4.));float f=fb(u*1.9+q*1.7+vec2(t,-t*.6));
vec3 c=mix(vec3(.05,.03,.12),A*.42,ss(.25,.75,f));c=mix(c,D*.38,ss(.45,.95,q.y)*(.5+M));c*=.55+.75*L;
for(int i=0;i<7;i++){float k=float(i),v=b[i];float y=(k-3.)*.10*max(1.,R.y/R.x*.8)+sin(u.x*(2.1+k*.33)+T*(.5+k*.07)+k*1.7)*(.05+.17*v)+sin(u.x*5.3-T*.8+k*2.1)*.045*v;
float d=abs(u.y-y);float g=(.0022+.0062*v)/(d+.0035);float h=ss(.20*v+.02,0.,d)*.17*v;
vec3 col=i<2?B:(i<5?A*1.25:D*1.15);col=mix(col,vec3(1.,.93,.8),clamp(g*.16,0.,.75));c+=col*(g*(.35+.9*v)+h);}
c=c/(1.+c*.32);gl_FragColor=vec4(pow(c,vec3(.92)),1);}"""
    const val KALEIDOSCOPE = """void main(){vec2 u=(gl_FragCoord.xy-.5*R)/min(R.x,R.y);float r=length(u),a=atan(u.y,u.x)+T*.07;float w=3.14159265/6.;
float g=mod(a,2.*w);g=abs(g-w);float v=bn(clamp(r*11.,0.,7.));
vec2 p=vec2(cos(g),sin(g))*r*(1.12-.20*L)*(1.+.10*v);
float s=T*.11;p=mat2(cos(s),-sin(s),sin(s),cos(s))*p;p+=vec2(.18*sin(T*.13),.16*cos(T*.17));
vec2 k=abs(fract(p*.75+.5)*2.-1.);vec3 c=texture2D(C,vec2(k.x,1.-k.y)).rgb;
vec2 p2=vec2(cos(g+.35),sin(g+.35))*(r*1.9-.12*M);vec2 k2=abs(fract(p2*.6+T*.02)*2.-1.);vec3 c2=texture2D(C,k2).rgb;
c=mix(c,1.-(1.-c)*(1.-c2*.85),.30+.35*M);c=mix(vec3(dot(c,vec3(.3,.6,.1))),c,1.28);
float ring=ss(.030,.0,abs(r-(.14+.40*fract(P))))*(1.-fract(P));c+=vec3(1.,.86,.6)*ring*.55;
float e=ss(.014,.0,g*r)+ss(.014,.0,(w-g)*r);c+=vec3(1.,.9,.75)*e*.10*(1.+3.*v);
c*=(.62+.62*v)*(1.12-.55*r*r);gl_FragColor=vec4(c,1);}"""
    const val TUNNEL = """vec2 path(float z){return vec2(sin(z*.19634954)*1.15+sin(z*.0981747704)*.9,cos(z*.147262156)*.95);}
float n0(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(H(i),H(i+vec2(1,0)),f.x),mix(H(i+vec2(0,1)),H(i+vec2(1,1)),f.x),f.y);}
float shape(vec2 q){float rd=length(q);float hx=max(abs(q.x)*.866+abs(q.y)*.5,abs(q.y))*1.045;return mix(rd,hx,ss(-.2,.5,sin(T*.21)));}
vec3 space(vec3 d){vec3 c=vec3(.01,.012,.045);vec2 a=vec2(atan(d.y,d.x),d.z)*vec2(1.6,2.4);float n=n0(a*2.+T*.02)*n0(a*4.3+3.);c+=mix(A,D,n0(a*1.3+9.))*n*1.5;for(int i=0;i<2;i++){float s=18.+15.*float(i);vec2 g=a*s,id=floor(g);float h=H(id+float(i)*31.);c+=vec3(1.,.95,.9)*step(.90,h)*ss(.30,.0,length(fract(g)-.5))*1.6*(.6+.4*sin(T*3.+h*70.));}return c;}
void main(){vec2 u=(gl_FragCoord.xy-.5*R)/min(R.x,R.y);float ro=sin(T*.17)*.5;u=mat2(cos(ro),-sin(ro),sin(ro),cos(ro))*u;
vec2 p0=path(Z),p1=path(Z+1.6);vec3 f=normalize(vec3(p1-p0,1.6)),rt=normalize(cross(vec3(0,1,0),f)),up=cross(f,rt);vec3 rd=normalize(f*.72+rt*u.x+up*u.y);
vec3 p=vec3(p0,Z);float t=0.,d=0.;for(int i=0;i<44;i++){vec3 q=p+rd*t;d=1.-shape(q.xy-path(q.z));if(d<.004||t>26.)break;t+=max(d*.72,.012);}
vec3 q=p+rd*t;vec2 l=q.xy-path(q.z);float a=atan(l.y,l.x)/6.2831853+.5;float z=q.z;
float n=24.;vec2 cell=vec2(a*n,z*2.),id=floor(cell),fr=fract(cell);id.x=mod(id.x,n);float zi=mod(id.y,640.);float s=abs(fract((id.x+.5)/n*2.)*2.-1.);float v=bn(clamp(s*7.6,0.,7.));
float h=H(vec2(id.x,zi)+.5);float sect=mod(floor(z/4.),480.),hs=H(vec2(sect,7.));float blur=clamp(t*.055,.02,.45);
vec2 ed=min(fr,1.-fr);float pan=ss(.02,.05+blur,ed.x)*ss(.03,.07+blur,ed.y);
vec3 deep=pow(mix(A,D,.5+.5*sin(z*.1308996939+T*.1)),vec3(.6)),hot=mix(deep,B*1.1,ss(.45,.95,v));
float on=step(1.-pow(v,1.25)*1.05,h);vec3 metal=vec3(.055,.055,.10)*(.6+.8*h)+deep*.05;vec3 c=metal*(.35+.65*pan);c+=hot*on*pan*(.35+1.5*v);
float k3=step(mod(sect,3.),.5);vec2 cu=vec2((fract(z/4.)),(fract(a*2.)-.22)/.56);float inC=k3*step(0.,cu.y)*step(cu.y,1.)*step(.04,cu.x)*step(cu.x,.96);float sideR=step(.5,a);cu.y=mix(cu.y,1.-cu.y,sideR);vec3 cov=texture2D(C,vec2(mix(cu.x,1.-cu.x,sideR),cu.y),clamp(t*.25,0.,4.)).rgb;c=mix(c,cov*(.55+.95*v+.25*L),inC);
float win=step(.5,mod(sect+1.,3.))*step(hs,.62)*(1.-k3);float wa=abs(fract(a*4.)-.5),wz=abs(fract(z/4.)-.5);float wd=ss(.36,.33,wa)*ss(.40,.38,wz)*win;float wf=ss(.40,.37,wa)*ss(.43,.415,wz)*win;c=mix(c,vec3(.02),wf);c=mix(c,space(rd),wd);c+=mix(deep,vec3(1.),.4)*(wf-wd)*.55*(.5+M);
float rb=abs(fract(z/4.+.5)-.5)*4.;float rib=ss(.10+t*.006,.03,rb);c=mix(c,vec3(.05,.05,.09),ss(.17,.12,rb));c+=mix(deep,vec3(1.,.95,.88),.55)*rib*(.55+1.6*L);
float wave=ss(1.6,.0,abs((z-Z)-P*17.))*(1.-P);c+=mix(B,vec3(1.,.9,.75),.4)*wave*(.25+.9*rib+.7*on*pan);
float fog=1.-exp(-t*.115);vec3 end=mix(deep,B,.45+.4*L);c=mix(c,end*(.40+.75*L),fog*fog*.95);
for(int i=0;i<3;i++){float k=float(i);float an=atan(u.y,u.x)/6.2831853+.5,r=length(u);float m=30.+16.*k;vec2 g=vec2(an*m,.26/r+Z*(.55+.2*k));vec2 gi=floor(g);gi.x=mod(gi.x,m);float gh=H(gi+k*19.);vec2 gf=fract(g)-.5;c+=vec3(.85,.93,1.)*step(.88,gh)*ss(.0010+.0045*r,.0,abs(gf.x)*6.283*r/m)*ss(.5,.0,abs(gf.y))*ss(.06,.4,r)*(.25+1.1*E+.5*L);}
c*=1.10-.45*dot(u,u);c=c/(1.+c*.30);gl_FragColor=vec4(pow(max(c,0.),vec3(.86)),1);}"""
}
