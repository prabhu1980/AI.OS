// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class JobReportTest {
    private static String parse(String input) throws IOException {
        return JobReport.read(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)));
    }

    public static void main(String[] args) throws Exception {
        String line = "AIOS jobs account=14/14 phone=4/4 speech=4/4 games=2/2";
        String partial = "AIOS jobs account=1/14 phone=0/4 speech=3/4 games=0/2";
        assert line.equals(parse("private data\n" + line + "\r\nprivate data"));
        assert partial.equals(parse(partial + "\n"));
        assert parse(line + " extra\n") == null;
        assert parse("extra " + line + "\n") == null;
        assert parse(line) == null;
        assert parse(line.replace("14/14", "15/14") + "\n") == null;
        assert parse(line.replace("4/4", "5/4") + "\n") == null;
        assert parse(new String(new char[16384]) + "\n" + line + "\n") == null;
        System.out.println("JobReportTest passed");
    }
}
