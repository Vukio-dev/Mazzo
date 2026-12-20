# Builds the Mazzo master SVGs. Run: python3 build.py (then outline.sh for the wordmark).
import math, sys
sys.path.insert(0, '../concepts')
EMBER, INK = '#F4562A', '#231A15'
def rr(cx,cy,w,h,r,deg):
    a=math.radians(deg); c,s=math.cos(a),math.sin(a)
    P=lambda x,y:(cx+x*c-y*s, cy+x*s+y*c); hw,hh=w/2,h/2
    pts=[(-hw+r,-hh),(hw-r,-hh),(hw,-hh+r),(hw,hh-r),(hw-r,hh),(-hw+r,hh),(-hw,hh-r),(-hw,-hh+r)]
    p=[P(*q) for q in pts]; f=lambda q:f"{q[0]:.2f} {q[1]:.2f}"; d=f"M{f(p[0])}"
    for i in range(0,8,2): d+=f" L{f(p[i+1])} A{r} {r} 0 0 1 {f(p[(i+2)%8])}"
    return d+" Z"
# main mark: two cards fanned ±9°, overlap is a real hole (evenodd)
MARK = f'{rr(98,126,104,156,14,-9)} {rr(158,126,104,156,14,9)}'   # 2px up = optical centre
# small cut (≤32 px): wider tilt + bigger radius so the hole stays open
SMALL = f'{rr(92,128,108,160,20,-15)} {rr(164,128,108,160,20,15)}'
WORD_STROKES=('<g fill="none" stroke="{c}" stroke-width="22" stroke-linejoin="miter" transform="{t}">'
 '<path d="M11 200 V136 A25 25 0 0 1 61 136 V200 M61 136 A25 25 0 0 1 111 136 V200"/>'
 '<circle cx="190" cy="150" r="39"/><path d="M229 100 V200"/>'
 '<path d="M258 111 H336 L258 189 H336"/><path d="M354 111 H432 L354 189 H432"/>'
 '<circle cx="500" cy="150" r="39"/></g>')
def svg(w,h,body,title='Mazzo logo'):
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}"><title>{title}</title>{body}</svg>'
sym=lambda d,c: f'<path fill="{c}" fill-rule="evenodd" d="{d}"/>'
files={
 'mazzo-symbol.svg': svg(256,256,sym(MARK,EMBER)),
 'mazzo-symbol-small.svg': svg(256,256,sym(SMALL,EMBER)),
 'mazzo-wordmark.svg': svg(552,100,WORD_STROKES.format(c=INK,t='translate(1,-100)')),
 'mazzo-horizontal.svg': svg(1016,256,sym(MARK,EMBER)+WORD_STROKES.format(c=INK,t='translate(300,-67) scale(1.3)')),
 'mazzo-horizontal-reversed.svg': svg(1016,256,sym(MARK,'#FFFFFF')+WORD_STROKES.format(c='#FFFFFF',t='translate(300,-67) scale(1.3)')),
 # stacked: symbol on top, wordmark (scale .8, 432 wide) centred under it
 'mazzo-stacked.svg': svg(512,400,f'<g transform="translate(128,0)">{sym(MARK,EMBER)}</g>'+WORD_STROKES.format(c=INK,t='translate(35,180) scale(0.8)')),
}
for n,s in files.items(): open(n,'w').write(s)
