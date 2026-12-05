#!/usr/bin/env python3
"""PNS Sentinel Debian research companion. Standard-library core."""
from __future__ import annotations
import argparse, hashlib, json, re, shutil, socket, struct, subprocess, zipfile
from collections import defaultdict
from pathlib import Path

SECRET_PATTERNS = [
    re.compile(rb"(?i)(bearer\s+)[A-Za-z0-9._~+/-]{12,}"),
    re.compile(rb"""(?i)(authorization|access_token|refresh_token|token|password|session|cookie)(["\s:=]+)[^\s,;"']{4,}"""),
]
def redact(data: bytes) -> bytes:
    out=data
    for pattern in SECRET_PATTERNS:
        out=pattern.sub(lambda m: m.group(1)+(m.group(2) if m.lastindex and m.lastindex>=2 else b"")+b"[REDACTED]",out)
    return out

def sha256_file(path: Path) -> str:
    h=hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda:f.read(1024*1024),b""): h.update(chunk)
    return h.hexdigest()

def tool_info(name: str) -> dict:
    exe=shutil.which(name)
    if not exe: return {"available":False}
    try:
        p=subprocess.run([exe,"--version"],capture_output=True,text=True,timeout=8)
        return {"available":True,"path":exe,"version":(p.stdout or p.stderr).strip().splitlines()[:2]}
    except Exception as exc: return {"available":True,"path":exe,"error":str(exc)}

def apk_inventory(path: Path, deep_dir: Path | None = None) -> dict:
    result={"kind":"apk_inventory","path":str(path),"size_bytes":path.stat().st_size,"sha256":sha256_file(path)}
    with zipfile.ZipFile(path) as archive:
        names=archive.namelist()
        result["zip"]={"entries":len(names),"dex_files":[n for n in names if re.fullmatch(r"classes(\d*)\.dex",n)],
          "native_libraries":[n for n in names if n.startswith("lib/") and n.endswith(".so")],
          "unity_assets":[n for n in names if "assets/bin/Data" in n or n.endswith(".assets") or n.endswith(".bundle")],
          "manifest_present":"AndroidManifest.xml" in names}
    result["analyzers"]={n:tool_info(n) for n in ("apkanalyzer","aapt","jadx","apktool","strings","Il2CppDumper","Il2CppInspector","AssetRipper")}
    if deep_dir is not None:
        deep_dir.mkdir(parents=True,exist_ok=True)
        jobs=[]
        commands=[
          ("jadx",["jadx","-d",str(deep_dir/"jadx"),str(path)]),
          ("apktool",["apktool","d","-f","-o",str(deep_dir/"apktool"),str(path)]),
          ("strings",["strings","-a","-n","6",str(path)]),
        ]
        for name,command in commands:
            if not shutil.which(name):
                jobs.append({"tool":name,"status":"unavailable"}); continue
            try:
                if name=="strings":
                    output=subprocess.run(command,capture_output=True,text=True,timeout=300)
                    if output.returncode==0: (deep_dir/"strings.txt").write_text(output.stdout,errors="replace")
                else:
                    output=subprocess.run(command,capture_output=True,text=True,timeout=1800)
                jobs.append({"tool":name,"status":"ok" if output.returncode==0 else "failed",
                  "returncode":output.returncode,"stderr_tail":output.stderr[-2000:]})
            except subprocess.TimeoutExpired:
                jobs.append({"tool":name,"status":"timeout"})
            except Exception as exc:
                jobs.append({"tool":name,"status":"error","error":str(exc)})
        result["deep_analysis"]={"output_dir":str(deep_dir),"jobs":jobs}
    if shutil.which("apkanalyzer"):
        try:
            p=subprocess.run(["apkanalyzer","manifest","application-id",str(path)],capture_output=True,text=True,timeout=30)
            if p.returncode==0: result["package_id"]=p.stdout.strip()
            else: result["package_id_error"]=p.stderr[-1000:]
        except Exception as exc: result["package_id_error"]=str(exc)
    return result

def parse_pcap(path: Path):
    """Yield sanitized IPv4 TCP/UDP records from classic PCAP Ethernet/raw-IP captures."""
    with path.open("rb") as f:
        hdr=f.read(24)
        if len(hdr)!=24: raise ValueError("truncated PCAP global header")
        formats={b"\xd4\xc3\xb2\xa1":("<",1e-6),b"\xa1\xb2\xc3\xd4":(">",1e-6),
                 b"\x4d\x3c\xb2\xa1":("<",1e-9),b"\xa1\xb2\x3c\x4d":(">",1e-9)}
        if hdr[:4] not in formats: raise ValueError("unsupported PCAP format; classic PCAP required")
        endian,scale=formats[hdr[:4]]
        _,major,minor,_,_,snaplen,linktype=struct.unpack(endian+"IHHIIII",hdr)
        if linktype not in (1,101): raise ValueError(f"unsupported linktype {linktype}; Ethernet or raw IPv4 required")
        while True:
            ph=f.read(16)
            if not ph: break
            if len(ph)!=16: raise ValueError("truncated PCAP packet header")
            sec,frac,caplen,origlen=struct.unpack(endian+"IIII",ph)
            pkt=f.read(caplen)
            if len(pkt)!=caplen: raise ValueError("truncated PCAP packet body")
            off=14 if linktype==1 else 0
            if linktype==1:
                if len(pkt)<14 or struct.unpack("!H",pkt[12:14])[0]!=0x0800: continue
            if len(pkt)<off+20 or pkt[off]>>4!=4: continue
            ihl=(pkt[off]&15)*4
            if ihl<20 or len(pkt)<off+ihl: continue
            total=struct.unpack("!H",pkt[off+2:off+4])[0]
            proto=pkt[off+9]
            src=socket.inet_ntoa(pkt[off+12:off+16]); dst=socket.inet_ntoa(pkt[off+16:off+20])
            frag=struct.unpack("!H",pkt[off+6:off+8])[0]
            if frag & 0x1fff: continue
            pos=off+ihl
            if proto==6:
                if len(pkt)<pos+20: continue
                sp,dp,seq,ack=struct.unpack("!HHII",pkt[pos:pos+12]); hlen=(pkt[pos+12]>>4)*4
                flags=pkt[pos+13]; payload=pkt[pos+hlen:min(len(pkt),off+total)]; transport="tcp"
            elif proto==17:
                if len(pkt)<pos+8: continue
                sp,dp=struct.unpack("!HH",pkt[pos:pos+4]); seq=ack=flags=0
                payload=pkt[pos+8:min(len(pkt),off+total)]; transport="udp"
            else: continue
            clean=redact(payload)
            yield {"timestamp":sec+frac*scale,"transport":transport,"src_ip":src,"src_port":sp,
              "dst_ip":dst,"dst_port":dp,"seq":seq,"ack":ack,"tcp_flags":flags,
              "captured_payload_bytes":len(payload),"payload_redacted_hex":clean.hex() if transport=="udp" else "",
              "payload_redacted_text":clean.decode("utf-8","replace")[:4096] if clean and transport=="udp" else "",
              "_payload_hex":payload.hex(),
              "payload_sha256":hashlib.sha256(payload).hexdigest(),"redaction_applied":clean!=payload,
              "original_length":origlen}

def tcp_streams(packets):
    """Best-effort per-direction TCP payload reassembly; gaps are retained as incomplete evidence."""
    groups=defaultdict(list)
    for packet in packets:
        if packet["transport"]=="tcp" and packet["captured_payload_bytes"]:
            key=(packet["src_ip"],packet["src_port"],packet["dst_ip"],packet["dst_port"])
            groups[key].append(packet)
    reports=[]
    for key,segments in groups.items():
        segments.sort(key=lambda p:p["seq"])
        assembled=bytearray(); expected=None; gaps=0
        for packet in segments:
            raw=bytes.fromhex(packet["_payload_hex"])
            seq=packet["seq"]
            if expected is None:
                assembled.extend(raw); expected=seq+len(raw); continue
            if seq>expected:
                gaps+=1
                assembled.extend(b"\n[GAP]\n")
                assembled.extend(raw); expected=seq+len(raw)
            elif seq+len(raw)>expected:
                overlap=expected-seq
                assembled.extend(raw[max(0,overlap):])
                expected=seq+len(raw)
        stream=redact(bytes(assembled))
        reports.append({"flow":list(key),"segments":len(segments),"reassembled_bytes":len(stream),
          "gaps_detected":gaps,"complete":gaps==0,"stream_redacted_hex":stream.hex(),
          "stream_redacted_text":stream.decode("utf-8","replace")[:16384],
          "candidate_frames":candidate_length_frames(stream) if gaps==0 else []})
    return reports

def candidate_length_frames(stream: bytes):
    """Test common 2/4-byte length prefixes; results are hypotheses, never protocol proof."""
    found=[]
    for width in (2,4):
        for endian in ("big","little"):
            for includes_header in (False,True):
                pos=0; frames=[]
                while pos+width<=len(stream) and len(frames)<256:
                    size=int.from_bytes(stream[pos:pos+width],endian)
                    frame_size=size if includes_header else size+width
                    if size<=0 or frame_size<width or frame_size>1024*1024 or pos+frame_size>len(stream): break
                    body=stream[pos:pos+frame_size]
                    frames.append({"offset":pos,"declared_length":size,"frame_bytes":frame_size,
                      "sha256":hashlib.sha256(body).hexdigest(),"redacted_hex":redact(body).hex()})
                    pos+=frame_size
                if len(frames)>=2 and pos==len(stream):
                    found.append({"length_width":width,"byte_order":endian,"length_includes_header":includes_header,
                      "frame_count":len(frames),"confidence":"heuristic_candidate","frames":frames})
    return found

def pcap_report(path: Path) -> dict:
    packets=list(parse_pcap(path)); flows=defaultdict(lambda:{"packets":0,"payload_bytes":0,"first":None,"last":None})
    for p in packets:
        key=(p["transport"],p["src_ip"],p["src_port"],p["dst_ip"],p["dst_port"]); flow=flows[key]
        flow["packets"]+=1; flow["payload_bytes"]+=p["captured_payload_bytes"]
        flow["first"]=p["timestamp"] if flow["first"] is None else min(flow["first"],p["timestamp"])
        flow["last"]=p["timestamp"] if flow["last"] is None else max(flow["last"],p["timestamp"])
    streams=tcp_streams(packets)
    for packet in packets: packet.pop("_payload_hex",None)
    return {"kind":"pcap_analysis","path":str(path),"sha256":sha256_file(path),"packet_count":len(packets),
      "flows":[{"key":list(k),**v} for k,v in flows.items()],"tcp_streams":streams,"packets":packets}

def correlate(events):
    ordered=sorted(events,key=lambda e:float(e.get("timestamp",0))); links=[]
    for i,event in enumerate(ordered):
        if event.get("channel") not in ("visual","game","network"): continue
        stamp=float(event.get("timestamp",0)); task=event.get("task_id") or event.get("session_id"); related=[]
        for other in ordered[max(0,i-40):i+41]:
            if other is event or abs(float(other.get("timestamp",0))-stamp)>5: continue
            other_task=other.get("task_id") or other.get("session_id")
            if task and other_task and task!=other_task: continue
            if other.get("channel") in ("apk","visual","game","network"): related.append(other)
        if related: links.append({"event":event,"related":related,"window_seconds":5,"confidence":"temporal_candidate_only"})
    return links

def main():
    parser=argparse.ArgumentParser(description="PNS Sentinel Debian research companion")
    sub=parser.add_subparsers(dest="cmd",required=True)
    apk=sub.add_parser("apk"); apk.add_argument("path",type=Path); apk.add_argument("--out",type=Path); apk.add_argument("--deep",action="store_true"); apk.add_argument("--out-dir",type=Path)
    pcap=sub.add_parser("pcap"); pcap.add_argument("path",type=Path); pcap.add_argument("--out",type=Path)
    corr=sub.add_parser("correlate"); corr.add_argument("events",type=Path); corr.add_argument("--out",type=Path)
    args=parser.parse_args()
    if args.cmd=="apk": result=apk_inventory(args.path,args.out_dir if args.deep else None)
    elif args.cmd=="pcap": result=pcap_report(args.path)
    else:
        events=[json.loads(line) for line in args.events.read_text().splitlines() if line.strip()]
        result={"kind":"event_correlation","candidate_links":correlate(events),"event_count":len(events)}
    output=json.dumps(result,ensure_ascii=False,indent=2)
    if args.out: args.out.write_text(output+"\n")
    else: print(output)
if __name__=="__main__": main()
