package com.tresys.nitf;

import org.apache.daffodil.tdml.Runner;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

public class TestJpeg2000 {

    private static Runner runner;

    @BeforeClass
    public static void setup() {
        runner = new Runner("/jpeg2000.tdml");
    }

    @AfterClass
    public static void shutdown() {
        runner.reset();
    }

    @Test
    public void test_jpeg2000_01() {
        runner.runOneTest("jpeg2000_01");
    }

}
