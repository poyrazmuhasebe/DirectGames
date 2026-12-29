# fixlibc.py FILES... : glibc's start makes two system calls that Android forbids apps (set_robust_list, rseq); both may fail or be missing, so they are answered here
import struct,sys
CALLS={99:0xd2800000, 293:0x928004a0} # mov x0,#0 ; mov x0,#-38 (ENOSYS)
for f in sys.argv[1:]:
    d=bytearray(open(f,'rb').read()); n=len(d)//4; w=struct.unpack(f'<{n}I',d[:n*4]); done={k:0 for k in CALLS}
    for i,x in enumerate(w):
        for nr,new in CALLS.items():
            if x==0xd2800008|(nr<<5):
                for j in range(i+1,min(i+12,n)):
                    if w[j]==0xd4000001: struct.pack_into('<I',d,j*4,new); done[nr]+=1; break
                    if (w[j]&0x1f)==8 and (w[j]>>23)==0x1a5: break
    open(f,'wb').write(d); print(f,done)
