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

package org.apache.jorphan.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.text.DateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;

import org.junit.jupiter.api.Test;

/** Tests for {@link Converter} */
public class TestConverter {

    @Test
    public void testGetCalendarObjectCalendarWithTimeAndNullDefault() {
        Calendar cal = new GregorianCalendar();
        Date time = cal.getTime();
        assertEquals(cal, Converter.getCalendar(time, null));
    }

    @Test
    public void testGetCalendarObjectCalendarWithNullAndCalendarAsDefault() {
        Calendar cal = new GregorianCalendar();
        assertEquals(cal, Converter.getCalendar(null, cal));
    }

    @Test
    public void testGetCalendarObjectCalendarWithValidStringAndNullDefault() {
        Calendar cal = new GregorianCalendar();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        Date time = cal.getTime();
        for (int formatId : new int[]{DateFormat.SHORT, DateFormat.MEDIUM,
                DateFormat.LONG, DateFormat.FULL}) {
            DateFormat formatter = DateFormat.getDateInstance(formatId);
            assertEquals(cal,
                    Converter.getCalendar(formatter.format(time), null));
        }
    }

    @Test
    public void testGetCalendarObjectCalendarWithInvalidStringAndNullDefault() {
        assertNull(Converter.getCalendar("invalid date", null));
    }

    @Test
    @SuppressWarnings({ "UndefinedEquals", "JavaUtilDate" })
    public void testGetDateObjectDateWithTimeAndNullDefault() {
        Date time = new Date();
        assertEquals(time, Converter.getDate(time, null));
    }

    @Test
    @SuppressWarnings({ "UndefinedEquals", "JavaUtilDate" })
    public void testGetDateObjectDateWithNullAndDateAsDefault() {
        Date date = new Date();
        assertEquals(date, Converter.getDate(null, date));
    }

    @Test
    @SuppressWarnings("UndefinedEquals")
    public void testGetDateObjectDateWithValidStringAndNullDefault() {
        Calendar cal = new GregorianCalendar();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        Date time = cal.getTime();
        for (int formatId : new int[]{DateFormat.SHORT, DateFormat.MEDIUM,
                DateFormat.LONG, DateFormat.FULL}) {
            DateFormat formatter = DateFormat.getDateInstance(formatId);
            assertEquals(time,
                    Converter.getDate(formatter.format(time), null));
        }
    }

    @Test
    public void testGetDateObjectDateWithInvalidStringAndNullDefault() {
        assertNull(Converter.getDate("invalid date", null));
    }

    @Test
    public void testGetCalendarFromOldDateKeepsItsTime() {
        // A fixed time far from now, so a calendar left at "now" fails.
        Date date = new Date(1000L);
        assertEquals(1000L, Converter.getCalendar(date, null).getTimeInMillis());
    }

    @Test
    public void testGetCalendarWithInvalidStringReturnsDefault() {
        Calendar def = new GregorianCalendar(2001, Calendar.FEBRUARY, 3);
        assertSame(def, Converter.getCalendar("invalid date", def));
    }

    @Test
    public void testConvertKeepsValueOfAssignableType() {
        Calendar cal = new GregorianCalendar(2001, Calendar.FEBRUARY, 3);
        assertSame(cal, Converter.convert(cal, Calendar.class));
    }

    @Test
    public void testConvertDateToCalendar() {
        Object converted = Converter.convert(new Date(1000L), Calendar.class);
        assertEquals(1000L, ((Calendar) converted).getTimeInMillis());
    }

    @Test
    public void testNullGivesDefault() {
        assertEquals(2.5f, Converter.getFloat(null, 2.5f));
        assertEquals(2.5d, Converter.getDouble(null, 2.5d));
        assertEquals(7, Converter.getInt(null, 7));
        assertEquals(7L, Converter.getLong(null, 7L));
        assertTrue(Converter.getBoolean(null, true));
        assertEquals("d", Converter.getString(null, "d"));
    }

    @Test
    public void testParsesStrings() {
        assertEquals(1.5f, Converter.getFloat("1.5"));
        assertEquals(1.5d, Converter.getDouble("1.5"));
        assertEquals(42, Converter.getInt("42"));
    }

    @Test
    public void testTruncatesNonIntegerNumbers() {
        // "3.7" does not parse as an int or long, so this needs the Number branch.
        assertEquals(3, Converter.getInt(3.7d, 0));
        assertEquals(3L, Converter.getLong(3.7d, 0L));
    }

    @Test
    public void testGetFileReturnsSameFile() {
        File file = new File("some.jmx");
        assertSame(file, Converter.getFile(file));
    }
}
