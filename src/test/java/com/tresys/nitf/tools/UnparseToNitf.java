package com.tresys.nitf.tools;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.util.List;

import org.apache.daffodil.api.Compiler;
import org.apache.daffodil.api.Daffodil;
import org.apache.daffodil.api.DataProcessor;
import org.apache.daffodil.api.Diagnostic;
import org.apache.daffodil.api.ProcessorFactory;
import org.apache.daffodil.api.UnparseResult;
import org.apache.daffodil.api.infoset.InfosetInputter;

/**
 * Unparses a Daffodil XML infoset (the same format as the *.ntf.xml TDML
 * fixtures) back into its original binary NITF file, using the NITF DFDL
 * schema bundled in this project's src/main/resources.
 *
 * Usage: UnparseToNitf <input.xml> <output.ntf>
 */
public final class UnparseToNitf {

    private static final String SCHEMA_RESOURCE = "/com/tresys/nitf/xsd/nitf.dfdl.xsd";

    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            System.err.println("Usage: UnparseToNitf <input.xml> <output.ntf>");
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

        try (InputStream xmlIn = new FileInputStream(args[0]);
             OutputStream ntfOut = new FileOutputStream(args[1])) {
            InfosetInputter inputter = Daffodil.newXMLTextInfosetInputter(xmlIn);
            WritableByteChannel channel = Channels.newChannel(ntfOut);
            UnparseResult result = dp.unparse(inputter, channel);
            if (result.isError()) {
                printDiagnostics(result.getDiagnostics());
                System.exit(1);
                return;
            }
        }

        System.out.println("Wrote " + args[1]);
    }

    private static void printDiagnostics(List<Diagnostic> diagnostics) {
        for (Diagnostic d : diagnostics) {
            System.err.println(d.toString());
        }
    }
}
