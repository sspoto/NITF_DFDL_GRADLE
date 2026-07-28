package com.tresys.nitf;

import org.apache.daffodil.tdml.Runner;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

public class TestCustomMetadata {

    private static Runner runner;

    @BeforeClass
    public static void setup() {
        runner = new Runner("/custom_metadata.tdml");
    }

    @AfterClass
    public static void shutdown() {
        runner.reset();
    }

    @Test
    public void test_custom_01() {
        runner.runOneTest("custom_01");
    }

}
