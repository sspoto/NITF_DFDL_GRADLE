package com.tresys.nitf;

import org.apache.daffodil.tdml.Runner;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

public class TestNTBBaseline {

    private static Runner runner;

    @BeforeClass
    public static void setup() {
        runner = new Runner("/NTBBaseline.tdml");
    }

    @AfterClass
    public static void shutdown() {
        runner.reset();
    }

    @Test
    public void test_i_3001a() {
        runner.runOneTest("i_3001a");
    }

    @Test
    public void test_i_3004g() {
        runner.runOneTest("i_3004g");
    }

    @Test
    public void test_i_3008a() {
        runner.runOneTest("i_3008a");
    }

    @Test
    public void test_i_3015a_parse() {
        runner.runOneTest("i_3015a_parse");
    }

    @Test
    public void test_i_3015a_unparse() {
        runner.runOneTest("i_3015a_unparse");
    }

    @Test
    public void test_i_3018a() {
        runner.runOneTest("i_3018a");
    }

    @Test
    public void test_i_3025b() {
        runner.runOneTest("i_3025b");
    }

    @Test
    public void test_i_3034c() {
        runner.runOneTest("i_3034c");
    }

    @Test
    public void test_i_3034f() {
        runner.runOneTest("i_3034f");
    }

    @Test
    public void test_i_3034f_decimal() {
        runner.runOneTest("i_3034f_decimal");
    }

    @Test
    public void test_i_3034f_geographic() {
        runner.runOneTest("i_3034f_geographic");
    }

    @Test
    public void test_i_3034f_military() {
        runner.runOneTest("i_3034f_military");
    }

    @Test
    public void test_i_3034f_utm_north() {
        runner.runOneTest("i_3034f_utm_north");
    }

    @Test
    public void test_i_3034f_utm_south() {
        runner.runOneTest("i_3034f_utm_south");
    }

    @Test
    public void test_i_3041a() {
        runner.runOneTest("i_3041a");
    }

    @Test
    public void test_i_3051e() {
        runner.runOneTest("i_3051e");
    }

    @Test
    public void test_i_3052a() {
        runner.runOneTest("i_3052a");
    }

    @Test
    public void test_i_3060a() {
        runner.runOneTest("i_3060a");
    }

    @Test
    public void test_i_3063f() {
        runner.runOneTest("i_3063f");
    }

    @Test
    public void test_i_3068a() {
        runner.runOneTest("i_3068a");
    }

    @Test
    public void test_i_3076a() {
        runner.runOneTest("i_3076a");
    }

    @Test
    public void test_i_3090m() {
        runner.runOneTest("i_3090m");
    }

    @Test
    public void test_i_3090u() {
        runner.runOneTest("i_3090u");
    }

    @Test
    public void test_i_3113g() {
        runner.runOneTest("i_3113g");
    }

    // Does not round trip - DAFFODIL-1559
    @Test
    public void test_i_3114e() {
        runner.runOneTest("i_3114e");
    }

    // Does not round trip - DAFFODIL-1559
    @Test
    public void test_i_3117ax() {
        runner.runOneTest("i_3117ax");
    }

    @Test
    public void test_i_3128b() {
        runner.runOneTest("i_3128b");
    }

    @Test
    public void test_i_3201c() {
        runner.runOneTest("i_3201c");
    }

    @Test
    public void test_i_3228c() {
        runner.runOneTest("i_3228c");
    }

    @Test
    public void test_i_3228e() {
        runner.runOneTest("i_3228e");
    }

    @Test
    public void test_i_3301a() {
        runner.runOneTest("i_3301a");
    }

    @Test
    public void test_i_3301h() {
        runner.runOneTest("i_3301h");
    }

    @Test
    public void test_i_3301k() {
        runner.runOneTest("i_3301k");
    }

    @Test
    public void test_i_3303a() {
        runner.runOneTest("i_3303a");
    }

    @Test
    public void test_i_3309a() {
        runner.runOneTest("i_3309a");
    }

    @Test
    public void test_i_3311a() {
        runner.runOneTest("i_3311a");
    }

    @Test
    public void test_i_3405a() {
        runner.runOneTest("i_3405a");
    }

    @Test
    public void test_i_3430a() {
        runner.runOneTest("i_3430a");
    }

    @Test
    public void test_i_3450c() {
        runner.runOneTest("i_3450c");
    }

    @Test
    public void test_i_5012c() {
        runner.runOneTest("i_5012c");
    }

    @Test
    public void test_ns3004f() {
        runner.runOneTest("ns3004f");
    }

    @Test
    public void test_ns3005b() {
        runner.runOneTest("ns3005b");
    }

    @Test
    public void test_ns3010a() {
        runner.runOneTest("ns3010a");
    }

    @Test
    public void test_ns3017a_parse() {
        runner.runOneTest("ns3017a_parse");
    }

    @Test
    public void test_ns3017a_unparse() {
        runner.runOneTest("ns3017a_unparse");
    }

    @Test
    public void test_ns3022b() {
        runner.runOneTest("ns3022b");
    }

    @Test
    public void test_ns3033b() {
        runner.runOneTest("ns3033b");
    }

    @Test
    public void test_ns3034d() {
        runner.runOneTest("ns3034d");
    }

    @Test
    public void test_ns3038a() {
        runner.runOneTest("ns3038a");
    }

    @Test
    public void test_ns3050a() {
        runner.runOneTest("ns3050a");
    }

    @Test
    public void test_ns3051v() {
        runner.runOneTest("ns3051v");
    }

    @Test
    public void test_ns3059a() {
        runner.runOneTest("ns3059a");
    }

    @Test
    public void test_ns3061a() {
        runner.runOneTest("ns3061a");
    }

    @Test
    public void test_ns3063h() {
        runner.runOneTest("ns3063h");
    }

    @Test
    public void test_ns3073a() {
        runner.runOneTest("ns3073a");
    }

    @Test
    public void test_ns3090i() {
        runner.runOneTest("ns3090i");
    }

    @Test
    public void test_ns3090q() {
        runner.runOneTest("ns3090q");
    }

    @Test
    public void test_ns3101b() {
        runner.runOneTest("ns3101b");
    }

    @Test
    public void test_ns3114a() {
        runner.runOneTest("ns3114a");
    }

    // Does not round trip - DAFFODIL-1559
    @Test
    public void test_ns3114i() {
        runner.runOneTest("ns3114i");
    }

    // Does not round trip - DAFFODIL-1559
    @Test
    public void test_ns3118b() {
        runner.runOneTest("ns3118b");
    }

    @Test
    public void test_ns3119b() {
        runner.runOneTest("ns3119b");
    }

    @Test
    public void test_ns3201a() {
        runner.runOneTest("ns3201a");
    }

    @Test
    public void test_ns3228b() {
        runner.runOneTest("ns3228b");
    }

    @Test
    public void test_ns3229b() {
        runner.runOneTest("ns3229b");
    }

    @Test
    public void test_ns3301b() {
        runner.runOneTest("ns3301b");
    }

    @Test
    public void test_ns3301e() {
        runner.runOneTest("ns3301e");
    }

    @Test
    public void test_ns3301j() {
        runner.runOneTest("ns3301j");
    }

    @Test
    public void test_ns3302a() {
        runner.runOneTest("ns3302a");
    }

    @Test
    public void test_ns3304a() {
        runner.runOneTest("ns3304a");
    }

    @Test
    public void test_ns3310a() {
        runner.runOneTest("ns3310a");
    }

    @Test
    public void test_ns3361c() {
        runner.runOneTest("ns3361c");
    }

    @Test
    public void test_ns3417c() {
        runner.runOneTest("ns3417c");
    }

    @Test
    public void test_ns3437a() {
        runner.runOneTest("ns3437a");
    }

    @Test
    public void test_ns3450e() {
        runner.runOneTest("ns3450e");
    }

    @Test
    public void test_ns5600a() {
        runner.runOneTest("ns5600a");
    }

}
