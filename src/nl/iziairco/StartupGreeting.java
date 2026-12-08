package nl.iziairco;

final class StartupGreeting {
    private StartupGreeting() {}
    static String key(int hour) {
        if (hour < 0 || hour > 23) throw new IllegalArgumentException("hour");
        if (hour < 6) return "welcome.night";
        if (hour < 12) return "welcome.morning";
        if (hour < 18) return "welcome.afternoon";
        return "welcome.evening";
    }
}
