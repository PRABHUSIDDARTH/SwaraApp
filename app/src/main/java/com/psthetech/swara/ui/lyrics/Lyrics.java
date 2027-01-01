package com.psthetech.swara.ui.lyrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Lyrics {
    private static final String TIME = "(\\d{1,7}):([0-5]\\d)(?:[.:](\\d{1,3}))?";
    private static final Pattern LINE_TIME = Pattern.compile("\\[" + TIME + "\\]");
    private static final Pattern WORD_TIME = Pattern.compile("<" + TIME + ">");
    private static final Pattern OFFSET = Pattern.compile("\\[offset:\\s*([+-]?\\d{1,10})\\s*\\]",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern METADATA = Pattern.compile("\\[(?:ar|al|ti|au|by|re|ve|length|lang|offset):[^\\]]*\\]",
            Pattern.CASE_INSENSITIVE);

    final List<Line> lines;
    final boolean timed;
    final long fileOffsetMs;

    Lyrics(List<Line> lines, boolean timed, long fileOffsetMs) {
        this.lines = Collections.unmodifiableList(new ArrayList<>(lines));
        this.timed = timed;
        this.fileOffsetMs = fileOffsetMs;
    }

    static Lyrics parse(String text) {
        List<Line> timedLines = new ArrayList<>();
        List<Line> plainLines = new ArrayList<>();
        long fileOffset = 0;
        for (String raw : text.replaceFirst("^\uFEFF", "").split("\\r\\n|\\n|\\r")) {
            String row = raw.trim();
            Matcher offset = OFFSET.matcher(row);
            if (offset.matches()) {
                fileOffset = Long.parseLong(offset.group(1));
                continue;
            }
            if (METADATA.matcher(row).matches()) continue;

            List<Long> starts = new ArrayList<>();
            Matcher stamp = LINE_TIME.matcher(row);
            int prefixEnd = 0;
            while (stamp.find(prefixEnd) && stamp.start() == prefixEnd) {
                starts.add(timeMs(stamp));
                prefixEnd = stamp.end();
            }
            if (starts.isEmpty()) {
                plainLines.add(new Line(0, raw, Collections.emptyList()));
                continue;
            }
            StringBuilder lineText = new StringBuilder();
            List<Word> words = new ArrayList<>();
            String body = row.substring(prefixEnd).trim();
            Matcher wordStamp = WORD_TIME.matcher(body);
            int previousEnd = 0;
            long currentWordTime = -1;
            while (wordStamp.find()) {
                appendSegment(lineText, words,
                        body.substring(previousEnd, wordStamp.start()), currentWordTime);
                currentWordTime = timeMs(wordStamp);
                previousEnd = wordStamp.end();
            }
            appendSegment(lineText, words, body.substring(previousEnd), currentWordTime);
            String line = lineText.toString();
            List<Word> sharedWords = Collections.unmodifiableList(words);
            for (long start : starts) {
                timedLines.add(new Line(start, line, sharedWords, start - starts.get(0)));
            }
        }
        if (timedLines.isEmpty()) {
            return new Lyrics(plainLines, false, 0);
        }
        timedLines.sort(Comparator.comparingLong(line -> line.timeMs));
        return new Lyrics(timedLines, true, fileOffset);
    }

    static void appendSegment(StringBuilder line, List<Word> words, String segment, long time) {
        int start = line.length();
        line.append(segment);
        if (time >= 0 && !segment.trim().isEmpty()) words.add(new Word(time, start, line.length()));
    }

    boolean hasText() {
        return lines.stream().anyMatch(line -> !line.text.trim().isEmpty());
    }

    int activeLine(long positionMs, long adjustmentMs) {
        if (!timed) return -1;
        long time = positionMs + fileOffsetMs - adjustmentMs;
        int low = 0;
        int high = lines.size();
        while (low < high) {
            int midpoint = (low + high) >>> 1;
            if (lines.get(midpoint).timeMs <= time) low = midpoint + 1;
            else high = midpoint;
        }
        return low - 1;
    }

    int activeWord(int lineIndex, long positionMs, long adjustmentMs) {
        if (lineIndex < 0) return -1;
        long time = positionMs + fileOffsetMs - adjustmentMs;
        List<Word> words = lines.get(lineIndex).words;
        for (int i = words.size() - 1; i >= 0; i--) {
            if (words.get(i).timeMs + lines.get(lineIndex).wordShiftMs <= time) return i;
        }
        return -1;
    }

    long seekPosition(int lineIndex, long adjustmentMs) {
        return Math.max(0, lines.get(lineIndex).timeMs - fileOffsetMs + adjustmentMs);
    }

    private static long timeMs(Matcher matcher) {
        String fraction = matcher.group(3);
        long milliseconds = 0;
        if (fraction != null) {
            milliseconds = Integer.parseInt((fraction + "00").substring(0, 3));
        }
        return Long.parseLong(matcher.group(1)) * 60_000L
                + Integer.parseInt(matcher.group(2)) * 1_000L + milliseconds;
    }

    static final class Line {
        final long timeMs;
        final String text;
        final List<Word> words;
        final long wordShiftMs;

        Line(long timeMs, String text, List<Word> words) {
            this(timeMs, text, Collections.unmodifiableList(new ArrayList<>(words)), 0);
        }

        private Line(long timeMs, String text, List<Word> words, long wordShiftMs) {
            this.timeMs = timeMs;
            this.text = text;
            this.words = words;
            this.wordShiftMs = wordShiftMs;
        }
    }

    static final class Word {
        final long timeMs;
        final int start;
        final int end;

        Word(long timeMs, int start, int end) {
            this.timeMs = timeMs;
            this.start = start;
            this.end = end;
        }
    }
}
