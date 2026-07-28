package com.tresys.nitf.tools;

import java.io.IOException;

import org.apache.daffodil.api.Compiler;
import org.apache.daffodil.api.Daffodil;
import org.apache.daffodil.api.DataProcessor;
import org.apache.daffodil.api.ProcessorFactory;

/** Compiles the standalone jpeg.dfdl.xsd schema (root element JFIF) once and shares it. */
final class Jfif {
    private static final String SCHEMA_RESOURCE = "/com/mitre/jpeg/xsd/jpeg.dfdl.xsd";
    private static DataProcessor processor;

    private Jfif() {}

    static synchronized DataProcessor processor() throws IOException {
        if (processor == null) {
            Compiler compiler = Daffodil.compiler();
            ProcessorFactory pf = compiler.compileResource(SCHEMA_RESOURCE);
            if (pf.isError()) {
                pf.getDiagnostics().forEach(System.err::println);
                throw new RuntimeException("failed to compile " + SCHEMA_RESOURCE);
            }
            DataProcessor dp = pf.onPath("/");
            if (dp.isError()) {
                dp.getDiagnostics().forEach(System.err::println);
                throw new RuntimeException("failed to prepare JFIF data processor");
            }
            processor = dp;
        }
        return processor;
    }
}
