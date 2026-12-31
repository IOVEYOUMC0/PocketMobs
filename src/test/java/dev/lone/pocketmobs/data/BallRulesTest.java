package dev.lone.pocketmobs.data;

import org.bukkit.Color;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class BallRulesTest
{
    @ParameterizedTest
    @CsvSource({"0,0,false", "100,99.999,true", "65.3,65.29,true", "65.3,65.3,false", "0.01,0.009,true"})
    void continuousPercentage(double chance, double roll, boolean succeeds)
    {
        assertEquals(succeeds, Ball.succeeds(chance, roll));
    }

    @ParameterizedTest
    @CsvSource({"-1,1,-1", "1,1,0", "5,1,4", "0,1,0", "1,10,0", "2,-1,2", "1,2147483647,0"})
    void usageLimits(int current, int spent, int expected)
    {
        assertEquals(expected, Ball.remainingUses(current, spent));
    }

    @Test
    void particleColors()
    {
        assertEquals(Color.fromRGB(0x112233), ParticleData.parseColor("#112233"));
        assertEquals(Color.fromARGB(0xff0112af), ParticleData.parseColor("0xFF0112af"));
        assertNull(ParticleData.parseColor(" "));
        assertThrows(IllegalArgumentException.class, () -> ParticleData.parseColor("nope"));
    }
}
