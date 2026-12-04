package org.minecraftsmp.dynamicshop.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Map;
import org.junit.Test;

public class WebMarketQuoteTest {

    @Test
    public void quantityIsKeptBetweenOneAndAFullInventory() {
        assertEquals(1, WebServer.quoteAmount(null));
        assertEquals(1, WebServer.quoteAmount("abc"));
        assertEquals(1, WebServer.quoteAmount("-5"));
        assertEquals(64, WebServer.quoteAmount(" 64 "));
        assertEquals(WebServer.MAX_QUOTE_AMOUNT, WebServer.quoteAmount("999999"));
    }

    @Test
    public void quoteReportsUnbuyableItemsAndUnlimitedStockAsNull() {
        Map<String, Object> open = WebServer.quoteMap("DIAMOND", 10, 1234.0, Integer.MAX_VALUE);
        assertEquals(1234.0, open.get("buyTotal"));
        assertNull(open.get("buyLimit"));

        Map<String, Object> closed = WebServer.quoteMap("DIAMOND", 10, -1.0, 3);
        assertNull(closed.get("buyTotal"));
        assertEquals(3, closed.get("buyLimit"));
    }
}
