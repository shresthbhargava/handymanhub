package com.handymanhub.pilot;

import com.handymanhub.pilot.service.Csv;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsvTest {

    @Test
    void quotesPerRfc4180WithCrlfLines() {
        Csv csv = new Csv("a", "b", "c", "d", "e");

        csv.row("plain", "one,two", "say \"hi\"", "line\nbreak", "carriage\rreturn");

        assertEquals("a,b,c,d,e\r\n"
                + "plain,\"one,two\",\"say \"\"hi\"\"\",\"line\nbreak\",\"carriage\rreturn\"\r\n", csv.toString());
    }

    @Test
    void neutralisesTextThatASpreadsheetWouldRunAsAFormula() {
        for (String start : new String[] {"=", "+", "-", "@", "\t"}) {
            Csv csv = new Csv("a");
            csv.row(start + "1");
            assertEquals("a\r\n'" + start + "1\r\n", csv.toString());
        }
        Csv quoted = new Csv("a", "b");
        quoted.row("\r1", "=HYPERLINK(\"x\",\"y\")");
        assertEquals("a,b\r\n\"'\r1\",\"'=HYPERLINK(\"\"x\"\",\"\"y\"\")\"\r\n", quoted.toString());
    }

    @Test
    void numbersAreUntouchedAndOtherValuesHaveFixedForms() {
        Csv csv = new Csv("a", "b", "c", "d", "e", "f", "g");

        csv.row(-3, -1.5, 2.0 / 3, true, false, Instant.parse("2026-01-02T03:04:05.000006Z"), null);

        assertEquals("a,b,c,d,e,f,g\r\n"
                + "-3,-1.500000,0.666667,true,false,2026-01-02T03:04:05.000006Z,\r\n", csv.toString());
    }

    @Test
    void decimalsAreWrittenPlainNeverInExponentForm() {
        Csv csv = new Csv("a", "b", "c", "d");

        csv.row(new BigDecimal("1E-7"), new BigDecimal("-0.3333"), new BigDecimal("2.0000"), new BigDecimal("1E+3"));

        assertEquals("a,b,c,d\r\n0.0000001,-0.3333,2.0000,1000\r\n", csv.toString());
    }
}
