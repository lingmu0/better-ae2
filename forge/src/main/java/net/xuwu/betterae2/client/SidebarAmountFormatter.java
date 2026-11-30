package net.xuwu.betterae2.client;

final class SidebarAmountFormatter
{
    private static final String[] UNITS = {"K", "M", "B", "T", "Qa", "Qi"};

    private SidebarAmountFormatter()
    {
    }

    static String format(long amount)
    {
        if (amount < 1_000L)
        {
            return Long.toString(amount);
        }

        int unit = 0;
        long divisor = 1_000L;
        while (unit + 1 < UNITS.length && amount / divisor >= 1_000L)
        {
            divisor *= 1_000L;
            unit++;
        }

        long whole = amount / divisor;
        // Calculate from the remainder to avoid overflow and never round into the next unit.
        long tenth = (amount % divisor) / (divisor / 10);
        return whole < 100 && tenth > 0
                ? whole + "." + tenth + UNITS[unit]
                : whole + UNITS[unit];
    }
}
