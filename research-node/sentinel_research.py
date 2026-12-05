#!/usr/bin/env python3
"""PNS Sentinel Debian research companion. Standard-library core; optional external analyzers."""
from __future__ import annotations
import argparse, hashlib, ipaddress, json, os, re, shutil, socket, struct, subprocess, sys, time, zipfile
from collections import defaultdict
from pathlib import Path

SECRET_PATTERNS = [
    re.compile(rb'(?i)(authorization|access_token|refresh_token|token|password|session|cookie)(["\\s:=]+)[^\\s,;"\\']{4,}'),
    re.compile(rb'(?i)(bearer\\s+)[A-Za-z0-9._~+/-]{12,}'),
]
def redact(data: bytes) -> bytes:
    out=data
    for p in SECRET_PATTERNS:
        out=p.sub(lambda m: m.group(1)+m.group(2)+b'[REDACTED]', out)
    return out

def sha256_file(path: Path) -> str:
    h=hashlib.sha256()
    with path.open('rb') as f:
        for chunk in iter(lambda:f.read(1024*1024),b''): h.update(chunk)
    return h.hexdigest()

def run_version(cmd):
    exe=shutil.which(cmd)
    if not exe: return {"available":False}
    try:
        p=subprocess.run([exe,"--version"],capture_output=True,text=True,timeout=8)
        return {"available":True,"path":exe,"version":(p.stdout or p.stderr).strip().splitlines()[:2]}
    except Exception as e: return {"available":True,"path":exe,"error":str(e)}

def apk_inventory(path: Path) -> dict:
    result={"kind":"apk_inventory","path":str(path),"size_bytes":path.stat().st_size,"sha256":sha256_file(path),"tools":{}}
    with zipfile.ZipFile(path) as z:
        names=z.namelist()
        result["zip"]={"entries":len(names),"dex_files":[n for n in names if re.fullmatch(r'classes(\\d*)\\.dex',n)],"native_libraries":[n for n in names if n.startswith('lib/') and n.endswith('.so')],"unity_assets":[n for n in names if 'assets/bin/Data' in n or n.endswith('.assets') or n.endswith('.bundle')],"manifest_present":"AndroidManifest.xml" in names}
    for tool in ("apkanalyzer","aapt","jadx","apktool","strings"):
        result["tools"][tool]=run_version(tool)
    if shutil.which("apkanalyzer"):
        try:
            p=subprocess.run(["apkanalyzer","manifest","application-id",str(path)],capture_output=True,text=True,timeout=30)
            result["package_id"]=p.stdout.strip() if p.returncode==0 else None
        except Exception as e: result["package_error"]=str(e)
    return result

def parse_pcap(path: Path):
    """Yield sanitized IPv4 TCP/UDP packet records from classic PCAP Ethernet/raw captures."""
    with path.open('rb') as f:
        hdr=f.read(24)
        if len(hdr)!=24: raise ValueError("truncated pcap global header")
        magic=hdr[:4]
        formats={b'\\xd4\\xc3\\xb2\\xa1':('<',1e-6),b'\\xa1\\xb2\\xc3\\xd4':('>',1e-6),b'\\x4d\\x3c\\xb2\\xa1':('<',1e-9),b'\\xa1\\xb2\\x3c\\x4d':('>',1e-9)}
        if magic not in formats: raise ValueError("unsupported pcap format (classic PCAP required)")
        endian,scale=formats[magic]
        _,major,minor,_,_,snaplen,linktype=struct.unpack(endian+'IHHIIII',hdr)
        if linktype not in (1,101): raise ValueError(f"unsupported linktype {linktype}; Ethernet(1) or raw IP(101) required")
        while True:
            ph=f.read(16)
            if not ph: break
            if len(ph)!=16: raise ValueError("truncated packet header")
            sec,frac,caplen,origlen=struct.unpack(endian+'IIII',ph)
            pkt=f.read(caplen)
            if len(pkt)!=caplen: raise ValueError("truncated packet body")
            ts=sec+frac*scale
            off=14 if linktype==1 else 0
            if linktype==1:
                if len(pkt)<14: continue
                etype=struct.unpack('!H',pkt[12:14])[0]
                if etype!=0x0800: continue
            if len(pkt)<off+20 or pkt[off]>>4!=4: continue
            ihl=(pkt[off]&15)*4
            if ihl<20 or len(pkt)<off+ihl: continue
            total=struct.unpack('!H',pkt[off+2:off+4])[0]
            proto=pkt[off+9]
            src=socket.inet_ntoa(pkt[off+12:off+16]); dst=socket.inet_ntoa(pkt[off+16:off+20])
            frag=struct.unpack('!H',pkt[off+6:off+8])[0]
            if frag & 0x1fff: continue
            pos=off+ihl
            if proto==6:
                if len(pkt)<pos+20: continue
                sp,dp,seq,ack=struct.unpack('!HHII',pkt[pos:pos+12]); thl=(pkt[pos+12]>>4)*4
                flags=pkt[pos+13]; payload=pkt[pos+thl:min(len(pkt),off+total)]
                transport='tcp'
            elif proto==17:
                if len(pkt)<pos+8: continue
                sp,dp,ulen=struct.unpack('!HHH',pkt[pos:pos+6]); seq=ack=0
                payload=pkt[pos+8:min(len(pkt),off+total)]; flags=0; transport='udp'
            else: continue
            clean=redact(payload)
            yield {"timestamp":ts,"transport":transport,"src_ip":src,"src_port":sp,"dst_ip":dst,"dst_port":dp,"seq":seq,"ack":ack,"tcp_flags":flags,"captured_payload_bytes":len(payload),"payload_redacted_hex":clean.hex(),"payload_redacted_text":clean.decode('utf-8','replace')[:4096] if clean else "","payload_sha256":hashlib.sha256(payload).hexdigest(),"redaction_applied":clean!=payload,"original_length":origlen}

def pcap_report(path: Path) -> dict:
    packets=list(parse_pcap(path)); flows=defaultdict(lambda:{"packets":0,"payload_bytes":0,"first":None,"last":None,"payload_hashes":[]})
    for p in packets:
        key=(p["transport"],p["src_ip"],p["src_port"],p["dst_ip"],p["dst_port"])
        f=flows[key]; f["packets"]+=1; f["payload_bytes"]+=p["captured_payload_bytes"]
        f["first"]=p["timestamp"] if f["first"] is None else min(f["first"],p["timestamp"])
        f["last"]=p["timestamp"] if f["last"] is None else max(f["last"],p["timestamp"])
        if p["captured_payload_bytes"]: f["payload_hashes"].append(p["payload_sha256"])
    return {"kind":"pcap_analysis","path":str(path),"sha256":sha256_file(path),"packet_count":len(packets),"flows":[{"key":list(k),**v} for k,v in flows.items()],"packets":packets}

def correlate(events):
    """Join APK/visual/game/network events by time window and shared task/session IDs."""
    normalized=sorted(events,key=lambda e:float(e.get("timestamp",0)))
    output=[]
    for i,e in enumerate(normalized):
        if e.get("channel") not in ("visual","game","network"): continue
        t=float(e.get("timestamp",0)); task=e.get("task_id") or e.get("session_id")
        related=[]
        for other in normalized[max(0,i-40):i+41]:
            if other is e: continue
            ot=float(other.get("timestamp",0))
            if abs(ot-t)>5: continue
            oid=other.get("task_id") or other.get("session_id")
            if task and oid and task!=oid: continue
            if other.get("channel") in ("apk","visual","game","network"): related.append(other)
        if related: output.append({"event":e,"related":related,"window_seconds":5,"confidence":"temporal_candidate_only"})
    return output

def main():
    ap=argparse.ArgumentParser(description="PNS Sentinel Debian research companion")
    sub=ap.add_subparsers(dest="cmd",required=True)
    a=sub.add_parser("apk"); a.add_argument("path",type=Path); a.add_argument("--out",type=Path)
    p=sub.add_parser("pcap"); p.add_argument("path",type=Path); p.add_argument("--out",type=Path)
    c=sub.add_parser("correlate"); c.add_argument("events",type=Path); c.add_argument("--out",type=Path)
    args=ap.parse_args()
    if args.cmd=="apk": result=apk_inventory(args.path)
    elif args.cmd=="pcap": result=pcap_report(args.path)
    else:
        events=[json.loads(line) for line in args.events.read_text().splitlines() if line.strip()]
        result={"kind":"event_correlation","candidate_links":correlate(events),"event_count":len(events)}
    encoded=json.dumps(result,ensure_ascii=False,indent=2)
    if args.out: args.out.write_text(encoded+"\n")
    else: print(encoded)
if __name__=="__main__": main()
