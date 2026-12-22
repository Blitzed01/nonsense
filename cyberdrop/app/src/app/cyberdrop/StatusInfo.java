package app.cyberdrop;

/** What the clock row, the date row and the footer show. */
final class StatusInfo {
    String clock = "", date = "", carrier = "";
    int battery = 100;
    boolean charging, saver;
    /** Status icons from left to right: drawable ids. */
    int[] icons = {};
}
