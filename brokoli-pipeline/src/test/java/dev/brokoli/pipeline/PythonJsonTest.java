package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PythonJsonTest {

    @Test
    void writesADoubleAsPythonsReprOfTheSameFloat() {
        Map<Double, String> repr = new LinkedHashMap<>();
        repr.put(0.0, "0.0");
        repr.put(-0.0, "-0.0");
        repr.put(0.5, "0.5");
        repr.put(3.0, "3.0");
        repr.put(-2.5, "-2.5");
        repr.put(1e15, "1000000000000000.0");
        repr.put(1e16, "1e+16");
        repr.put(123456789012345678.0, "1.2345678901234568e+17");
        repr.put(0.0001, "0.0001");
        repr.put(1e-05, "1e-05");
        repr.put(0.00012, "0.00012");
        repr.put(1.5e300, "1.5e+300");
        repr.put(5e-324, "5e-324");
        repr.put(1.7976931348623157e308, "1.7976931348623157e+308");
        repr.put(9007199254740992.0, "9007199254740992.0");
        repr.put(0.1 + 0.2, "0.30000000000000004");
        repr.put(1e21, "1e+21");
        repr.put(1e22, "1e+22");
        repr.put(1e23, "1e+23");
        repr.put(100.0, "100.0");
        repr.put(1234.5678, "1234.5678");
        repr.put(-1e-07, "-1e-07");

        repr.forEach((value, python) -> assertThat(PythonJson.repr(value)).as("%s", value).isEqualTo(python));
    }

    @Test
    void writesTextKeysAndValuesAsPythonsJsonDumpsWithSortedKeysAndAsciiOnly() {
        String text = "q\" b\\ n\n r\r t\t bs\b ff\f nul" + (char) 0 + " us" + (char) 0x1f + " del" + (char) 0x7f
                + " e" + (char) 0xe9 + " snow" + (char) 0x2603 + " emoji" + Character.toString(0x1F600) + " tilde~";
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("z", 1);
        value.put(String.valueOf((char) 0xe9), 2);
        value.put("a", Arrays.asList(true, false, null, BigInteger.TWO.pow(70)));
        value.put("B", text);
        value.put(Character.toString(0x1F600), 0);
        value.put(String.valueOf((char) 0xffff), 1);

        assertThat(PythonJson.dumps(JsonValues.of("vars", value))).isEqualTo("{\"B\":\"q\\\" b\\\\ n\\n r\\r t\\t"
                + " bs\\b ff\\f nul\\u0000 us\\u001f del\\u007f e\\u00e9 snow\\u2603 emoji\\ud83d\\ude00"
                + " tilde~\",\"a\":[true,false,null,1180591620717411303424],\"z\":1,\"\\u00e9\":2,\"\\uffff\":1,"
                + "\"\\ud83d\\ude00\":0}");
    }
}
