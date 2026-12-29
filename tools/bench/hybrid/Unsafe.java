package testcontent;

// Even an unreferenced helper in the same jar prevents engine entry.
public final class Unsafe {
    private static final class Helper {
        static final StringBuilder shared=new StringBuilder();
    }
}
