package com.sonnn.litematicaflow.optimization;

import java.util.concurrent.atomic.AtomicInteger;

import com.sonnn.litematicaflow.config.FlowConfig;

/**
 * Tracks lossless optimization runtime state and telemetry (VRAM buffers reclaimed,
 * per-frame immediate rebuild throttling, and active GPU uploader counts).
 */
public final class FlowOptimizationManager {
    private static final FlowOptimizationManager INSTANCE = new FlowOptimizationManager();

    private int immediateRebuildsThisFrame = 0;
    private final AtomicInteger totalBuffersFreed = new AtomicInteger(0);
    private volatile int lastActiveGpuUploaders = 0;
    private volatile int lastQueuedRebuilds = 0;

    private FlowOptimizationManager() {}

    public static FlowOptimizationManager getInstance() {
        return INSTANCE;
    }

    public void beginFrame() {
        this.immediateRebuildsThisFrame = 0;
    }

    public boolean tryConsumeImmediateRebuild() {
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.smoothRebuildBudget) {
            return true;
        }
        if (this.immediateRebuildsThisFrame < cfg.maxImmediateChunksPerFrame) {
            this.immediateRebuildsThisFrame++;
            return true;
        }
        return false;
    }

    public long computeEffectiveFinishTimeNano(long originalFinishTimeNano) {
        FlowConfig cfg = FlowConfig.get();
        if (!cfg.smoothRebuildBudget) {
            return originalFinishTimeNano;
        }
        long budgetNanos = cfg.rebuildFrameBudgetMs * 1_000_000L;
        long capped = System.nanoTime() + budgetNanos;
        if (originalFinishTimeNano <= 0L) {
            return capped;
        }
        return Math.min(originalFinishTimeNano, capped);
    }

    public void recordBufferFreed() {
        this.totalBuffersFreed.incrementAndGet();
    }

    public void updateStats(int activeGpuUploaders, int queuedRebuilds) {
        this.lastActiveGpuUploaders = activeGpuUploaders;
        this.lastQueuedRebuilds = queuedRebuilds;
    }

    public int getTotalBuffersFreed() {
        return this.totalBuffersFreed.get();
    }

    public int getLastActiveGpuUploaders() {
        return this.lastActiveGpuUploaders;
    }

    public int getLastQueuedRebuilds() {
        return this.lastQueuedRebuilds;
    }
}
