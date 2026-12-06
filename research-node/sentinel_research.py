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
    """Yield sanitized IPv4/IPv6 TCP/UDP records from classic PCAP or PCAPNG."""
    # Lazy import avoids a module cycle: the format decoder uses this module's
    # shared redaction function only when it decodes an actual packet.
    from pns_capture_formats import parse_capture
    yield from parse_capture(path)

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
