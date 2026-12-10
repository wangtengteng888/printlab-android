package org.localprint.mobile;

import java.util.*;

/** Pages are one-based. Selected source pages are ordered before they are grouped. */
final class PagePlan {
    static List<List<Integer>> sheets(int pageCount, String ranges, int perSheet, boolean reverse) {
        if (pageCount <= 0 || !Arrays.asList(1, 2, 4, 6, 9).contains(perSheet))
            throw new IllegalArgumentException("页数或每张页数无效");
        NavigableSet<Integer> pages = new TreeSet<>();
        if (ranges.trim().isEmpty()) {
            for (int page = 1; page <= pageCount; page++) pages.add(page);
        } else {
            for (String item : ranges.replace('，', ',').split(",", -1)) {
                String[] pair = item.trim().split("-", -1);
                int first, last;
                try {
                    if (pair.length > 2) throw new NumberFormatException();
                    first = Integer.parseInt(pair[0].trim());
                    last = pair.length == 1 ? first : Integer.parseInt(pair[1].trim());
                } catch (NumberFormatException e) { throw new IllegalArgumentException("页码格式示例：1,3-5"); }
                if (first <= 0 || last < first || last > pageCount)
                    throw new IllegalArgumentException("页码必须在 1 到 " + pageCount + " 之间，区间按升序填写");
                for (int page = first; page <= last; page++) pages.add(page);
            }
        }
        List<List<Integer>> result = new ArrayList<>();
        List<Integer> sheet = null;
        for (int page : reverse ? pages.descendingSet() : pages) {
            if (sheet == null || sheet.size() == perSheet) {
                sheet = new ArrayList<>();
                result.add(sheet);
            }
            sheet.add(page);
        }
        return result;
    }
}
