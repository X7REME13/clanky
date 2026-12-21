package com.localai.baritoneai.core;

/** Toda habilidad termina en OK o en FALLO con un motivo que se loguea y se le cuenta al modelo. */
public record SkillResult(Status status, String reason) {
    public enum Status { RUNNING, OK, FAILED }

    public static final SkillResult RUNNING = new SkillResult(Status.RUNNING, "");

    public static SkillResult ok(String detail) {
        return new SkillResult(Status.OK, detail);
    }

    public static SkillResult failed(String reason) {
        return new SkillResult(Status.FAILED, reason);
    }

    public boolean running() { return status == Status.RUNNING; }
    public boolean isOk() { return status == Status.OK; }
}
