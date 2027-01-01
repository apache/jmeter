/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to you under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.jmeter.functions;

import static org.apache.jmeter.functions.FunctionTestHelper.makeParams;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Year;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.zone.ZoneRules;
import java.util.Collection;
import java.util.Random;
import java.util.TimeZone;
import java.util.function.BooleanSupplier;

import org.apache.jmeter.engine.util.CompoundVariable;
import org.apache.jmeter.junit.JMeterTestCase;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.threads.JMeterContext;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.threads.JMeterVariables;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class TestTimeShiftFunction extends JMeterTestCase {

    private Function function;
    private SampleResult result;
    private JMeterVariables vars;
    private JMeterContext jmctx = null;
    private String value;

    @BeforeEach
    void setUp() {
        jmctx = JMeterContextService.getContext();
        vars = new JMeterVariables();
        jmctx.setVariables(vars);
        jmctx.setPreviousResult(result);
        result = new SampleResult();
        function = new TimeShift();
    }

    private static void assertDateEquals(LocalDateTime expected, LocalDateTime actual, Duration delta) {
        Duration diff = Duration.between(expected, actual);
        if (diff.abs().compareTo(delta) > 0) {
            fail(expected + " should be within " + delta + " of " + actual + ", actual diff is " + diff);
        }
    }

    @Test
    void testDatePlusOneDay() throws Exception {
        Collection<CompoundVariable> params = makeParams("yyyy-dd-MM", "2017-01-01", "P1D", "");
        function.setParameters(params);
        value = function.execute(result, null);
        assertEquals("2017-02-01", value);
    }

    @Test
    void testDatePlusOneDayInVariable() throws Exception {
        Collection<CompoundVariable> params = makeParams("yyyy-dd-MM", "2017-01-01", "P1d", "VAR");
        function.setParameters(params);
        function.execute(result, null);
        assertEquals("2017-02-01", vars.get("VAR"));
    }

    @Test
    void testDatePlusComplexPeriod() throws Exception {
        Collection<CompoundVariable> params = makeParams("yyyy-dd-MM HH:m", "2017-01-01 12:00", "P+32dT-1H-5m", "VAR");
        function.setParameters(params);
        String value = function.execute(result, null);
        assertEquals("2017-02-02 10:55", value);
    }

    @Test
    void testDefault() throws Exception {
        Collection<CompoundVariable> params = makeParams("", "", "", "");
        function.setParameters(params);
        value = function.execute(result, null);
        long resultat = Long.parseLong(value);
        LocalDateTime nowFromFunction = LocalDateTime.ofInstant(Instant.ofEpochMilli(resultat),
                TimeZone.getDefault().toZoneId());
        assertDateEquals(LocalDateTime.now(ZoneId.systemDefault()), nowFromFunction, Duration.ofSeconds(5));
    }

    @Test
    void testNowPlusOneDay() throws Exception {
        Collection<CompoundVariable> params = makeParams("yyyy-MM-dd", "", "P1d", "");
        function.setParameters(params);
        value = function.execute(result, null);
        LocalDate tomorrow = LocalDate.now(ZoneId.systemDefault()).plusDays(1);
        LocalDate tomorrowFromFunction = LocalDate.parse(value);
        assertEquals(tomorrow, tomorrowFromFunction);
    }

    @Test
    void testNowWithComplexPeriod() throws Exception {
        // Workaround to skip test, when we know it will fail
        // See Bug 65217 and PR 561 for discussions on how to fix the underlying issue
        Assumptions.assumeFalse(dstChangeAhead("P10DT-1H-5M5S"));

        Collection<CompoundVariable> params = makeParams("yyyy-MM-dd'T'HH:mm:ss", "", "P10DT-1H-5M5S", "");
        function.setParameters(params);
        value = function.execute(result, null);
        LocalDateTime futureDate = LocalDateTime.now(ZoneId.systemDefault())
                .plusDays(10).plusHours(-1).plusMinutes(-5).plusSeconds(5);
        LocalDateTime futureDateFromFunction = LocalDateTime.parse(value);
        assertDateEquals(futureDate, futureDateFromFunction, Duration.ofSeconds(1));
    }

    private static BooleanSupplier dstChangeAhead(String duration) {
        return () -> {
            ZoneId defaultZoneId = ZoneId.systemDefault();
            Instant now = LocalDateTime.now(defaultZoneId).atZone(defaultZoneId).toInstant();
            Instant then = LocalDateTime.now(defaultZoneId).plus(Duration.parse(duration))
                    .atZone(defaultZoneId).toInstant();
            ZoneRules rules = defaultZoneId.getRules();
            Duration nowDST = rules.getDaylightSavings(now);
            Duration thenDST = rules.getDaylightSavings(then);
            return !nowDST.equals(thenDST);
        };
    }

    @Test
    void testPotentialBugWithComplexPeriod() throws Exception {
        Collection<CompoundVariable> params = makeParams("yyyy-MM-dd'T'HH:mm:ss", "2017-12-21T12:00:00",
                "P10DT-1H-5M5S", "");
        function.setParameters(params);
        value = function.execute(result, null);
        LocalDateTime futureDateFromFunction = LocalDateTime.parse(value);

        DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd' 'HH:mm:ss");
        LocalDateTime baseDate = LocalDateTime.parse("2017-12-21 12:00:00", dateFormat);
        LocalDateTime futureDate = baseDate.plusDays(10).plusHours(-1).plusMinutes(-5).plusSeconds(5);
        assertDateEquals(futureDate, futureDateFromFunction, Duration.ofSeconds(1));
    }

    @Test
    void testShiftWithTimeZone() throws Exception {
        String pattern = "yyyy-MM-dd'T'HH:mm:ss.SSSZ";
        String timeString = "2017-12-21T12:00:00.000+0100";
        Collection<CompoundVariable> params = makeParams(pattern, timeString, "P10DT-1H-5M5S", "");
        function.setParameters(params);
        value = function.execute(result, null);
        ZonedDateTime futureDateFromFunction = ZonedDateTime.parse(value, DateTimeFormatter.ofPattern(pattern));

        DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern(pattern);
        LocalDateTime baseDate = ZonedDateTime.parse(timeString, dateFormat).toLocalDateTime();
        LocalDateTime futureDate = baseDate.plusDays(10).plusHours(-1).plusMinutes(-5).plusSeconds(5);
        assertDateEquals(futureDate, futureDateFromFunction.toLocalDateTime(), Duration.ofSeconds(1));
    }

    static void main(String[] args) {
        System.out.println(java.time.Duration.parse("P10DT-1H-5M5S").toMillis());
    }

    @Test
    void testWrongAmountToAdd() throws Exception {
        // Nothing is add with wrong value, so check if return is now
        Collection<CompoundVariable> params = makeParams("", "", "qefv1Psd", "");
        function.setParameters(params);
        value = function.execute(result, null);
        long resultat = Long.parseLong(value);
        LocalDateTime nowFromFunction = LocalDateTime.ofInstant(Instant.ofEpochMilli(resultat),
                TimeZone.getDefault().toZoneId());
        assertDateEquals(LocalDateTime.now(ZoneId.systemDefault()), nowFromFunction, Duration.ofSeconds(5));
    }

    @Test
    void testWrongFormatDate() throws Exception {
        Collection<CompoundVariable> params = makeParams("hjfdjyra:fd", "", "P1D", "");
        function.setParameters(params);
        value = function.execute(result, null);
        assertEquals("", value);
    }

    @Test
    void testRandomPeriod() throws Exception {
        Random r = new Random();
        int randomInt = r.ints(1, 60).limit(1).findFirst().getAsInt();
        vars.put("random", String.valueOf(randomInt));
        Collection<CompoundVariable> params = makeParams("yyyy-MM-dd'T'HH:mm:ss", "", "PT${random}M", "");
        function.setParameters(params);
        value = function.execute(result, null);
        LocalDateTime randomFutureDate = LocalDateTime.parse(value);
        LocalDateTime checkFutureDate = LocalDateTime.now(ZoneId.systemDefault()).plusMinutes(randomInt);
        assertDateEquals(checkFutureDate, randomFutureDate, Duration.ofSeconds(5));
        randomInt = r.ints(1, 60).limit(1).findFirst().getAsInt();
        vars.put("random", String.valueOf(randomInt));
        value = function.execute(result, null);
        randomFutureDate = LocalDateTime.parse(value);
        checkFutureDate = LocalDateTime.now(ZoneId.systemDefault()).plusMinutes(randomInt);
        assertDateEquals(checkFutureDate, randomFutureDate, Duration.ofSeconds(5));
    }

    @Test
    void testNowPlusOneDayWithLocale() throws Exception {
        Collection<CompoundVariable> params = makeParams("yyyy-MMMM-dd", "2017-juillet-01", "P1D", "fr_FR", "");
        function.setParameters(params);
        value = function.execute(result, null);
        assertEquals("2017-juillet-02", value);
        params = makeParams("yyyy-MMMM-dd", "2017-July-01", "P1D", "en_EN", "");
        function.setParameters(params);
        value = function.execute(result, null);
        assertEquals("2017-July-02", value);
        params = makeParams("yyyy-MMMM-dd", "2017-julio-01", "P1D", "es_ES", "");
        function.setParameters(params);
        value = function.execute(result, null);
        assertEquals("2017-julio-02", value);
        params = makeParams("yyyy-MMMM-dd", "2017-Juli-01", "P1D", "de_DE", "");
        function.setParameters(params);
        value = function.execute(result, null);
        assertEquals("2017-Juli-02", value);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            "yyyy-MM-dd HH:mm:ss.SSS      | 2025-06-15 14:30:15.123       | PT1H | 2025-06-15 15:30:15.123",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX | 2025-06-15T14:30:15.123+02:00 | PT1H | 2025-06-15T15:30:15.123+02:00",
            "yyyyMMddHHmmssSSS            | 20250615143015123             | PT1H | 20250615153015123",
            "yyyy-MM-dd hh:mm a           | 2025-06-15 02:30 PM           | PT1H | 2025-06-15 03:30 PM",
            "yyyy-MM-dd hh:mm a           | 2025-06-15 02:30 AM           | PT1H | 2025-06-15 03:30 AM",
            "yyyy-MM-dd KK:mm a           | 2025-06-15 02:30 PM           | PT1H | 2025-06-15 03:30 PM",
            "yyyy-MM-dd kk:mm             | 2025-06-15 14:30              | PT1H | 2025-06-15 15:30",
            "uuuu-MM-dd                   | 2025-06-15                    | P1D  | 2025-06-16",
            "yyyy-DDD                     | 2024-045                      | P1D  | 2024-046",
            "yyyy-DDD HH:mm               | 2024-045 10:30                | PT1H | 2024-045 11:30",
            "EEE, dd MMM yyyy             | Wed, 14 Feb 2024              | P1D  | Thu, 15 Feb 2024",
            "yyyy-MM-dd DDD               | 2024-02-14 045                | P1D  | 2024-02-15 046",
            "YYYY-'W'ww-EEE               | 2024-W03-Tue                  | P1D  | 2024-W03-Wed",
    })
    void testDateIsNotOverriddenByDefaults(String format, String date, String shift, String expected) throws Exception {
        function.setParameters(makeParams(format, date, shift, "en_US", ""));
        assertEquals(expected, function.execute(result, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"en_US", "de_DE"})
    void testWeekBasedDate(String locale) throws Exception {
        function.setParameters(makeParams("YYYY-'W'ww-e", "2024-W03-2", "P1D", locale, ""));
        assertEquals("2024-W03-3", function.execute(result, null));
    }

    @Test
    void testWeekWithoutDayOfWeek() throws Exception {
        String week = Year.now() + "-W01";
        function.setParameters(makeParams("YYYY-'W'ww", week, "PT1H", "en_US", ""));
        assertEquals(week, function.execute(result, null));
    }

    @Test
    void testWeekBasedYearWithMonthAndDay() throws Exception {
        Year year = Year.now();
        function.setParameters(makeParams("YYYY-MM-dd", year + "-06-15", "P1D", "en_US", ""));
        assertEquals(year + "-06-16", function.execute(result, null));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            "yyyy-MM-dd               | 2025-06-15                | PT23H59M | 2025-06-15",
            "yyyy-MM                  | 2024-02                   | P29D     | 2024-03",
            "yyyy-ww                  | 2024-01                   | P1D      | 2024-01",
            "EEE uuuu-MM              | Thu 2024-02               | P1D      | Fri 2024-02",
            "yyyy                     | 2025                      | P365D    | 2026",
            "dd/MM                    | 15/06                     | P1D      | 16/06",
            // 02-29 becomes 02-28 when the current year is not a leap year
            "MM-dd                    | 02-29                     | P1D      | 03-01",
            "HH:mm                    | 14:30                     | PT1H     | 15:30",
            "HH:mm                    | 24:00                     | PT1H     | 01:00",
            "yyyy-MM-dd kk:mm         | 2025-06-15 24:00          | PT1H     | 2025-06-15 01:00",
            "yyyy-MM-dd hh:mm a       | 2025-06-15 12:00 AM       | PT1H     | 2025-06-15 01:00 AM",
            // Without both the hour and AM/PM, the hour of day still comes from the default
            "yyyy-MM-dd a             | 2025-06-15 AM             | PT1H     | 2025-06-15 AM",
            "yyyy-MM-dd hh:mm         | 2025-06-15 12:30          | PT1H     | 2025-06-15 01:30",
            "yyyy-MM-dd 'h'           | 2025-06-15 h              | P1D      | 2025-06-16 h",
            "yyyy-MM-dd'T'HH:mm:ssXXX | 2025-06-15T14:30:15+02:00 | PT1H     | 2025-06-15T15:30:15+02:00",
    })
    void testMissingFieldsUseDefaults(String format, String date, String shift, String expected) throws Exception {
        function.setParameters(makeParams(format, date, shift, "en_US", ""));
        assertEquals(expected, function.execute(result, null));
    }

    @Test
    void testOptionalTime() throws Exception {
        function.setParameters(makeParams("yyyy-MM-dd[ hh:mm a]", "${date}", "PT1H", "en_US", ""));
        vars.put("date", "2025-06-15");
        assertEquals("2025-06-15 01:00 AM", function.execute(result, null));
        vars.put("date", "2025-06-15 02:30 PM");
        assertEquals("2025-06-15 03:30 PM", function.execute(result, null));
        vars.put("date", "2025-06-15");
        assertEquals("2025-06-15 01:00 AM", function.execute(result, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not a date", "2025-13-01T00:00:00+02:00", "2025-06-15T14:30:15+99:00"})
    void testWrongDateToShift(String date) throws Exception {
        function.setParameters(makeParams("yyyy-MM-dd'T'HH:mm:ssXXX", date, "", "en_US", ""));
        value = function.execute(result, null);
        LocalDateTime nowFromFunction = OffsetDateTime.parse(value)
                .atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        assertDateEquals(LocalDateTime.now(ZoneId.systemDefault()), nowFromFunction, Duration.ofSeconds(5));
    }
}
