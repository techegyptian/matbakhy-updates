import sys
f=sys.argv[1]; fixes=dict(l.split('|',1) for l in sys.stdin.read().split('\n') if '|' in l)
out=[]
for l in open(f).read().split('\n'):
    p=l.split('|')
    if len(p)==9 and p[0] in fixes: p[8]=fixes[p[0]]
    out.append('|'.join(p))
open(f,'w').write('\n'.join(out))
