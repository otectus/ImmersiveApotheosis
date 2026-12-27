package com.otectus.immersiveapotheosis.smoketest;

import com.google.gson.Gson;
import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Direct OpenGL framebuffer-to-ffmpeg MP4 recorder with synchronized PipeWire game audio capture
 * and millisecond-accurate event/sound telemetry logs for frame-by-frame QA review.
 */
final class VideoClipRecorder {
    private static final int FPS = 20;
    private static final long FRAME_INTERVAL_NS = 1_000_000_000L / FPS;
    private static final Gson GSON = new Gson();

    private final Path outDir;
    private final String clipName;
    private final int width;
    private final int height;
    private final long startNs;
    private final ByteBuffer readBuffer;
    private volatile byte[] latestFrame;
    private final Process ffmpeg;
    private final Thread writerThread;
    private final BufferedWriter eventLog;

    private volatile boolean active = true;
    private long lastCaptureNs;
    private int framesWritten;

    VideoClipRecorder(Path outDir, String clipName) throws IOException {
        this.outDir = outDir;
        this.clipName = clipName;
        Minecraft mc = Minecraft.getInstance();
        int fbW = mc.getMainRenderTarget().width;
        int fbH = mc.getMainRenderTarget().height;
        // H.264 yuv420p requires even width and height.
        this.width = fbW & ~1;
        this.height = fbH & ~1;
        this.readBuffer = BufferUtils.createByteBuffer(this.width * this.height * 3);

        Files.createDirectories(outDir);
        Files.createDirectories(outDir.resolve(clipName + "_frames"));
        Path mp4 = outDir.resolve(clipName + ".mp4");
        Path logPath = outDir.resolve(clipName + "_events.jsonl");
        this.eventLog = Files.newBufferedWriter(logPath, StandardCharsets.UTF_8);

        String audioSource = System.getenv("IA_AUDIO_MONITOR");
        List<String> cmd = new ArrayList<>();
        cmd.add("ffmpeg");
        cmd.add("-y");
        cmd.add("-loglevel");
        cmd.add("warning");
        cmd.add("-f");
        cmd.add("rawvideo");
        cmd.add("-pix_fmt");
        cmd.add("rgb24");
        cmd.add("-s");
        cmd.add(this.width + "x" + this.height);
        cmd.add("-framerate");
        cmd.add(String.valueOf(FPS));
        cmd.add("-i");
        cmd.add("pipe:0");
        if (audioSource != null && !audioSource.isBlank()) {
            cmd.add("-f");
            cmd.add("pulse");
            cmd.add("-i");
            cmd.add(audioSource);
        }
        cmd.add("-vf");
        cmd.add("vflip,scale=1280:-2:flags=lanczos");
        cmd.add("-fps_mode");
        cmd.add("cfr");
        cmd.add("-r");
        cmd.add(String.valueOf(FPS));
        cmd.add("-c:v");
        cmd.add("libx264");
        cmd.add("-preset");
        cmd.add("veryfast");
        cmd.add("-crf");
        cmd.add("18");
        cmd.add("-pix_fmt");
        cmd.add("yuv420p");
        if (audioSource != null && !audioSource.isBlank()) {
            cmd.add("-c:a");
            cmd.add("aac");
            cmd.add("-b:a");
            cmd.add("128k");
            cmd.add("-shortest");
        }
        cmd.add("-movflags");
        cmd.add("+faststart");
        cmd.add(mp4.toAbsolutePath().toString());

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectError(outDir.resolve(clipName + "_ffmpeg.log").toFile());
        this.ffmpeg = pb.start();
        this.startNs = System.nanoTime();
        this.lastCaptureNs = 0L;

        OutputStream ffmpegIn = new BufferedOutputStream(this.ffmpeg.getOutputStream(), 1 << 20);
        this.writerThread = new Thread(() -> {
            try {
                // Wait briefly for the first framebuffer snapshot, then pace exact 20 FPS wallclock frames
                // so H.264 video stays locked 1:1 with real-time PulseAudio!
                long waitDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (active && latestFrame == null && System.nanoTime() < waitDeadline) {
                    Thread.sleep(5);
                }
                long nextTickNs = System.nanoTime();
                while (active) {
                    byte[] frame = latestFrame;
                    if (frame != null) {
                        ffmpegIn.write(frame);
                        framesWritten++;
                    }
                    nextTickNs += FRAME_INTERVAL_NS;
                    long sleepNs = nextTickNs - System.nanoTime();
                    if (sleepNs > 1_000_000L) {
                        Thread.sleep(sleepNs / 1_000_000L, (int) (sleepNs % 1_000_000L));
                    } else if (sleepNs < -FRAME_INTERVAL_NS * 4L) {
                        nextTickNs = System.nanoTime();
                    }
                }
                ffmpegIn.flush();
                ffmpegIn.close();
            } catch (Exception e) {
                ImmersiveApotheosis.LOGGER.warn("VideoClipRecorder writer error on {}: {}", clipName, e.toString());
            }
        }, "ia-video-writer-" + clipName);
        this.writerThread.setDaemon(true);
        this.writerThread.start();

        logEvent("clip_start", Map.of("clip", clipName, "width", width, "height", height,
                "fps", FPS, "audio", audioSource != null ? audioSource : "none"));
    }

    /** Must be called on the OpenGL render thread at RenderTickEvent.END. */
    void captureIfDue() {
        if (!active) return;
        long now = System.nanoTime();
        if (lastCaptureNs != 0L && now - lastCaptureNs < FRAME_INTERVAL_NS) return;
        lastCaptureNs = now;

        Minecraft mc = Minecraft.getInstance();
        int fbW = mc.getMainRenderTarget().width;
        int fbH = mc.getMainRenderTarget().height;
        if (fbW < width || fbH < height) return;

        readBuffer.clear();
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glReadPixels(0, 0, width, height, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, readBuffer);
        byte[] bytes = new byte[width * height * 3];
        readBuffer.get(bytes);
        latestFrame = bytes;
    }

    void captureKeyframe(String tag) {
        Minecraft mc = Minecraft.getInstance();
        Path dir = outDir.resolve(clipName + "_frames");
        String fname = String.format(Locale.ROOT, "%05dms_%s.png", elapsedMs(), tag.replaceAll("[^a-zA-Z0-9_-]", "_"));
        try {
            Screenshot.grab(dir.toFile(), fname, mc.getMainRenderTarget(), c -> {});
            logEvent("keyframe", Map.of("tag", tag, "file", fname));
        } catch (Exception e) {
            ImmersiveApotheosis.LOGGER.warn("Keyframe failed {}: {}", tag, e.toString());
        }
    }

    void logEvent(String type, Map<String, Object> data) {
        if (eventLog == null) return;
        try {
            long ms = elapsedMs();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("t", formatTimestamp(ms));
            row.put("ms", ms);
            row.put("type", type);
            row.putAll(data);
            synchronized (eventLog) {
                eventLog.write(GSON.toJson(row));
                eventLog.newLine();
            }
        } catch (IOException ignored) {}
    }

    long elapsedMs() {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }

    static String formatTimestamp(long ms) {
        long sec = ms / 1000L;
        long remMs = ms % 1000L;
        return String.format(Locale.ROOT, "%02d:%02d.%03d", sec / 60L, sec % 60L, remMs);
    }

    void stop() {
        if (!active) return;
        logEvent("clip_end", Map.of("frames", framesWritten));
        active = false;
        try {
            writerThread.join(10_000L);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        try {
            ffmpeg.waitFor(15, TimeUnit.SECONDS);
            if (ffmpeg.isAlive()) ffmpeg.destroyForcibly();
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        try {
            synchronized (eventLog) {
                eventLog.flush();
                eventLog.close();
            }
        } catch (IOException ignored) {}
        ImmersiveApotheosis.LOGGER.info("SHOWCASE saved {}.mp4 ({} frames, {})",
                clipName, framesWritten, formatTimestamp(elapsedMs()));
    }
}
