import { useEffect, useRef, useState } from "react";

export type PreviewClip = { url: string; time: number; extension: string };

export function MirrorPreview({ onSave, onEnd }: { onSave: (clip: PreviewClip) => void; onEnd: () => void }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const focus = useRef<{ x: number; y: number } | null>(null);
  const recording = useRef<MediaRecorder | null>(null);
  const [started, setStarted] = useState(0);
  const [seconds, setSeconds] = useState(0);
  const [message, setMessage] = useState("");
  const save = useRef(onSave);
  save.current = onSave;

  useEffect(() => {
    const element = canvas.current!;
    const paint = element.getContext("2d");
    const image = new Image();
    image.src = "/assets/quiettv/tv-coast.png";
    function draw() {
      if (!paint) return;
      if (image.complete && image.naturalWidth) paint.drawImage(image, 0, 0, element.width, element.height);
      const point = focus.current;
      if (point) {
        paint.beginPath();
        paint.arc(point.x * element.width, point.y * element.height, 16, 0, Math.PI * 2);
        paint.strokeStyle = "white";
        paint.lineWidth = 4;
        paint.stroke();
      }
    }
    const timer = window.setInterval(draw, 100);
    function hidden() { if (document.hidden) onEnd(); }
    document.addEventListener("visibilitychange", hidden);
    return () => {
      clearInterval(timer);
      document.removeEventListener("visibilitychange", hidden);
      if (recording.current?.state === "recording") recording.current.stop();
    };
  }, [onEnd]);

  useEffect(() => {
    if (!started) return;
    const timer = window.setInterval(() => {
      const elapsed = Math.floor((Date.now() - started) / 1000);
      setSeconds(elapsed);
      if (elapsed >= 180 && recording.current?.state === "recording") recording.current.stop();
    }, 250);
    return () => clearInterval(timer);
  }, [started]);

  function record() {
    if (recording.current?.state === "recording") { recording.current.stop(); return; }
    const element = canvas.current;
    if (!element?.captureStream || typeof MediaRecorder === "undefined") { setMessage("当前浏览器不支持录屏。"); return; }
    const stream = element.captureStream(10);
    try {
      const mimeType = ["video/mp4", "video/webm"].find(type => MediaRecorder.isTypeSupported(type));
      const recorder = new MediaRecorder(stream, mimeType ? { mimeType } : undefined);
      const chunks: Blob[] = [];
      const time = Date.now();
      recorder.ondataavailable = event => { if (event.data.size) chunks.push(event.data); };
      recorder.onstop = () => {
        stream.getTracks().forEach(track => track.stop());
        if (chunks.length) {
          const blob = new Blob(chunks, { type: recorder.mimeType });
          save.current({ url: URL.createObjectURL(blob), time, extension: blob.type.includes("mp4") ? "mp4" : "webm" });
        }
        recording.current = null;
        setStarted(0);
      };
      recording.current = recorder;
      recorder.start();
      setMessage(""); setSeconds(0); setStarted(time);
    } catch {
      stream.getTracks().forEach(track => track.stop());
      setMessage("浏览器未能开始录屏。");
    }
  }
  return <>
    <canvas ref={canvas} aria-label="电视实时画面，可点击或滑动" width={640} height={360}
      style={{ width: "100%", aspectRatio: "16/9", background: "black", touchAction: "none" }}
      onPointerDown={event => event.currentTarget.setPointerCapture(event.pointerId)}
      onPointerMove={event => {
        if (!event.buttons) return;
        const rect = event.currentTarget.getBoundingClientRect();
        focus.current = { x: (event.clientX - rect.left) / rect.width, y: (event.clientY - rect.top) / rect.height };
      }}
      onPointerUp={event => {
        const rect = event.currentTarget.getBoundingClientRect();
        focus.current = { x: (event.clientX - rect.left) / rect.width, y: (event.clientY - rect.top) / rect.height };
      }}/>
    {message && <p role="status">{message}</p>}
    <button className="qt-primary" onClick={record}>{started ? "停止并保存  " + Math.floor(seconds / 60) + ":" + String(seconds % 60).padStart(2, "0") : "开始录屏"}</button>
    <button className="qt-text-button" onClick={onEnd}>结束查看</button>
  </>;
}
