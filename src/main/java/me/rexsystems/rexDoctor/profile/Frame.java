package me.rexsystems.rexDoctor.profile;

import java.util.ArrayList;
import java.util.List;

/**
 * One line of a stack trace.
 */
public record Frame(String className, String methodName) {

    public static List<Frame> of(StackTraceElement[] trace) {
        List<Frame> frames = new ArrayList<>(trace.length);
        for (StackTraceElement element : trace) {
            frames.add(new Frame(element.getClassName(), element.getMethodName()));
        }
        return frames;
    }

    @Override
    public String toString() {
        return className + "." + methodName;
    }
}
