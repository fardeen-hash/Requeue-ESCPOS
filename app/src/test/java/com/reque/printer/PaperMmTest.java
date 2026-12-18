package com.reque.printer;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Paper sizes are stored in cm and shown in mm. */
public class PaperMmTest {
    @Test
    public void showsWholeMillimetresWithoutDecimals() {
        assertEquals("80", MainActivity.mm(8.0f));
        assertEquals("58", MainActivity.mm(5.8f));
        assertEquals("0", MainActivity.mm(0f));
    }

    @Test
    public void keepsHalfMillimetres() {
        assertEquals("2.5", MainActivity.mm(0.25f));
    }
}
