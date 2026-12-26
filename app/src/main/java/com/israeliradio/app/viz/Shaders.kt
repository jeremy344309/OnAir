package com.israeliradio.app.viz

/** The small programs that run on the graphics chip. Lengths are parts of the picture's smaller side; T is time, L M E the low, middle and high sounds. */
internal object Shaders {
    const val COMMON = """precision highp float;float ss(float a,float b,float x){float t=clamp((x-a)/(b-a),0.,1.);return t*t*(3.-2.*t);}
uniform vec2 R;uniform float T,HIT,DAY,HI;
float H(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
vec3 pal(vec3 night,vec3 dusk,vec3 dawn){return DAY<.5?mix(dusk,night,ss(0.,1.,DAY*2.)):mix(night,dawn,ss(0.,1.,DAY*2.-1.));}
vec3 hor(){return pal(vec3(.16,.24,.52),vec3(1.,.50,.30),vec3(1.,.66,.56));}
vec3 sky(float y){vec3 top=pal(vec3(.015,.02,.09),vec3(.10,.05,.24),vec3(.12,.20,.46)),mid=pal(vec3(.07,.08,.28),vec3(.50,.16,.42),vec3(.52,.40,.66));y=clamp(y,0.,1.);return mix(mix(hor(),mid,ss(0.,.32,y)),top,ss(.22,1.,y));}
vec3 sunc(){return pal(vec3(.80,.90,1.),vec3(1.,.80,.50),vec3(1.,.90,.68));}"""
    const val SKY_V = "attribute vec4 v;void main(){gl_Position=vec4(v.xy,.9999,1.);}"
    const val SKY_F = """uniform float HZ;uniform vec4 S;
float n2(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(H(i),H(i+vec2(1,0)),f.x),mix(H(i+vec2(0,1)),H(i+vec2(1,1)),f.x),f.y);}
void main(){vec2 u=(gl_FragCoord.xy-.5*R)/min(R.x,R.y);float y=u.y-HZ,ay=abs(y);if(y<0.){u.x+=sin(ay*160.-T*3.)*.006*(1.-ay);}
vec3 c=sky(ay*1.25);float night=1.-abs(DAY*2.-1.);vec2 sp=vec2(S.x,S.y);float d=length(vec2(u.x,ay)-sp);
vec3 sc=sunc();float mo=ss(.35,.75,night);float disc=ss(S.z+.004,S.z-.004,d);float crat=mo*(.75+.25*n2(vec2(u.x,ay)*26.+3.));c=mix(c,sc*mix(1.,crat,mo),disc);
c+=sc*(.030+.02*HIT)/(d*d*7.+.05)*mix(1.,.45,mo);
vec2 q=floor(vec2(u.x,ay)*95.);float h=H(q);vec2 f=fract(vec2(u.x,ay)*95.)-.5;c+=step(.975,h)*ss(.34,.0,length(f))*(.5+.5*sin(T*2.+h*300.))*ss(.10,.45,ay)*(.25+.9*night)*(1.-disc);
float au=0.;for(int i=0;i<3;i++){float k=float(i);float yy=.30+.09*k+.05*sin(u.x*(2.6+k)+T*(.25+.07*k)+k*2.)+.03*n2(vec2(u.x*5.+T*.3,k));float e=ay-yy;au+=ss(.22,.0,e)*ss(-.012,.012,e)*(.55+.45*n2(vec2(u.x*34.+k*9.,T*.7)));}
c+=mix(vec3(.10,.95,.65),vec3(.65,.25,.95),ss(.3,.6,ay))*au*night*HI*.85*(1.-disc);
float cl=n2(vec2(u.x*2.2-T*.03,ay*13.))*n2(vec2(u.x*5.-T*.05,ay*22.+4.));c+=hor()*ss(.22,.55,cl)*.42*ss(.03,.12,ay)*ss(.42,.18,ay)*(1.-disc*.6);
float s0=S.w;if(s0<1.&&y>0.){vec2 a=vec2(-.42+s0*.9,.52-s0*.20)-vec2(u.x,ay);vec2 dir=normalize(vec2(.9,-.20));float al=dot(a,dir),pe=length(a-dir*al);c+=vec3(1.)*ss(.004,.0,pe)*ss(.22,.0,al)*step(0.,al)*(1.-s0)*(.4+.6*night);}
if(y<0.)c=c*.62;gl_FragColor=vec4(c,1);}"""
    const val LAND_V = """attribute vec4 v;attribute vec3 n;uniform mat4 M;uniform float F,LIFT,SCR;varying vec3 P,N;varying float W;void main(){float z=v.z-SCR,k=v.y>0.?LIFT*(1.+.16*step(.5,v.w)*HIT*ss(-.6,1.8,z)):1.;P=vec3(v.x,v.y*k,z);N=normalize(vec3(n.x*k,1.,n.z*k));W=v.w;gl_Position=M*vec4(P.x,P.y*F,P.z,1.);}"""
    const val LAND_F = """uniform float F,ZO;varying vec3 P,N;varying float W;
float n2(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);vec2 a=mod(i,128.),b=mod(i+1.,128.);return mix(mix(H(a),H(vec2(b.x,a.y)),f.x),mix(H(vec2(a.x,b.y)),H(b),f.x),f.y);}
void main(){if(P.y<.0)discard;float night=1.-abs(DAY*2.-1.);vec3 n=normalize(N);vec2 wp=vec2(P.x,P.z+ZO);float nr=ss(5.,.5,P.z);float g=n2(wp*5.)*.5+n2(wp*13.)*.3+mix(.1,n2(wp*37.)*.2+(n2(wp*90.)-.5)*.35,nr);
vec3 L=normalize(vec3(.32,.42,.80));float lit=clamp(dot(n,L)*.75+.35,0.,1.);float side=clamp(dot(n,normalize(vec3(-.7,.5,-.5))),0.,1.);
vec3 low=pal(vec3(.07,.14,.27),vec3(.22,.13,.28),vec3(.17,.24,.28)),rock=pal(vec3(.17,.23,.46),vec3(.55,.22,.38),vec3(.50,.37,.46)),grass=pal(vec3(.06,.26,.32),vec3(.16,.32,.33),vec3(.24,.44,.34));
vec3 c=mix(mix(low,grass,ss(.0,.25,P.y)*n.y*n.y),rock,ss(.14,.60,P.y+.45*(1.-n.y)));c*=.80+.75*g;
c=c*(.70+1.75*lit*sunc())+hor()*side*.24+hor()*pow(1.-abs(n.y),2.)*lit*.30;
float snow=ss(1.15,1.65,P.y+.5*g+.45*n.y-.25);c=mix(c,mix(vec3(.62,.70,.95),sunc(),lit)*(.75+.35*lit),snow*.92);
c+=mix(vec3(.15,.95,.85),vec3(1.,.55,.25),ss(.4,1.4,P.y))*ss(.55,1.,W)*.85*ss(.045,.0,abs(fract(P.y*4.)-.5))*exp(-P.z*.10);
float fog=1.-exp(-pow(max(P.z,0.)*.085,1.7));c=mix(c,hor()*1.02,clamp(fog,0.,1.)*.97);if(F<0.)c=c*.62+hor()*.05;gl_FragColor=vec4(c,1);}"""
    const val WATER_V = "attribute vec4 v;uniform mat4 M;varying vec3 P;void main(){P=v.xyz;gl_Position=M*vec4(v.xyz,1.);}"
    const val WATER_F = """uniform vec4 S;uniform float ZO;varying vec3 P;
float n2(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);vec2 a=mod(i,128.),b=mod(i+1.,128.);return mix(mix(H(a),H(vec2(b.x,a.y)),f.x),mix(H(vec2(a.x,b.y)),H(b),f.x),f.y);}
void main(){float z=P.z+ZO;float a=n2(vec2(P.x*12.,z*21.)+T*.7),b=n2(vec2(P.x*32.,z*53.)-T*.9);float gl=ss(.56,.82,a*.5+b*.55)*ss(.7,4.2,P.z);
float path=exp(-pow((P.x-S.x*P.z*.55)*1.5,2.));vec3 c=sunc()*gl*(path*1.5+.10)*(1.+.8*HIT);float al=.16+gl*(.22+.6*path);float fog=1.-exp(-pow(max(P.z,0.)*.085,1.7));gl_FragColor=vec4(mix(c+vec3(.02,.05,.10),hor(),fog*.9),mix(al,.95,fog*fog));}"""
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
