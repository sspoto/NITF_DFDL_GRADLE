package com.tresys.nitf.tools;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

import org.apache.daffodil.api.Compiler;
import org.apache.daffodil.api.Daffodil;
import org.apache.daffodil.api.DataProcessor;
import org.apache.daffodil.api.Diagnostic;
import org.apache.daffodil.api.InputSourceDataInputStream;
import org.apache.daffodil.api.ParseResult;
import org.apache.daffodil.api.ProcessorFactory;
import org.apache.daffodil.api.infoset.InfosetOutputter;

/**
 * Scratch/dev-only helper: parses a binary NITF file using the project's
 * schema and writes Daffodil's own XML text infoset representation - the
 * inverse of UnparseToNitf. Used to (re)generate golden *_infoset.xml
 * fixtures with correct outputValueCalc'd values instead of hand-guessed
 * placeholders.
 *
 * Usage: ParseNitf <input.ntf> <output.xml>
 */
public final class ParseNitf {

    private static final String SCHEMA_RESOURCE = "/com/tresys/nitf/xsd/nitf.dfdl.xsd";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("Usage: ParseNitf <input.ntf> <output.xml>");
            System.exit(1);
            return;
        }

        Compiler compiler = Daffodil.compiler();
        ProcessorFactory pf = compiler.compileResource(SCHEMA_RESOURCE);
        if (pf.isError()) {
            printDiagnostics(pf.getDiagnostics());
            System.exit(1);
            return;
        }

        DataProcessor dp = pf.onPath("/");
        if (dp.isError()) {
            printDiagnostics(dp.getDiagnostics());
            System.exit(1);
            return;
        }

        try (InputStream in = new FileInputStream(args[0]);
             OutputStream out = new FileOutputStream(args[1])) {
            InputSourceDataInputStream isdis = Daffodil.newInputSourceDataInputStream(in);
            InfosetOutputter outputter = Daffodil.newXMLTextInfosetOutputter(out, true);
            ParseResult result = dp.parse(isdis, outputter);
            if (result.isError()) {
                printDiagnostics(result.getDiagnostics());
                System.exit(1);
                return;
            }
        }

        System.out.println("wrote " + args[1]);
    }

    private static void printDiagnostics(List<Diagnostic> diagnostics) {
        for (Diagnostic d : diagnostics) {
            System.err.println(d.toString());
        }
    }
}
