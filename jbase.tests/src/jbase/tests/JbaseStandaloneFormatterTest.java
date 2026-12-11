package jbase.tests;

import org.eclipse.xtext.testing.InjectWith;
import org.eclipse.xtext.testing.XtextRunner;
import org.eclipse.xtext.testing.formatter.FormatterTestHelper;
import org.eclipse.xtext.testing.formatter.FormatterTestRequest;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.google.inject.Inject;

import jbase.formatting2.JbaseFormatter;

@RunWith(XtextRunner.class)
@InjectWith(JbaseInjectorProvider.class)
public class JbaseStandaloneFormatterTest {

	@Inject
	private StandaloneFormatterTestHelper formatterTestHelper;

	static class StandaloneFormatterTestHelper extends FormatterTestHelper {
		@Inject
		private JbaseFormatter formatter;

		@Override
		protected JbaseFormatter createFormatter(FormatterTestRequest request) {
			return formatter;
		}
	}

	@Test
	public void formatsJbaseNodesAndInheritedXbaseNodes() {
		formatterTestHelper.assertFormatted(request -> {
			request.setUseSerializer(false);
			request.setToBeFormatted("""
				{
					int[] values=new int [ 1 ];
					values [ 0 ]=++ values [ 0 ];
					Object value=new Object(){};
					int n=value instanceof String text?text.length():0;
					assert n>=0:"length";
					outer : for(final String item:new String[]{"a"}){
						continue   outer ;
						break   outer ;
					}
					try(final var reader=new java.io.StringReader("a")){reader.read();}
					int result=switch(n){case 0,1:yield 1;default:yield 2;};
				}
				""".stripTrailing().replace("\n", System.lineSeparator()));
			request.setExpectation("""
				{
					int[] values = new int[1];
					values[0] = ++values[0];
					Object value = new Object() {
					};
					int n = value instanceof String text ? text.length() : 0;
					assert n >= 0 : "length";
					outer: for (final String item : new String[] {"a"}) {
						continue outer;
						break outer;
					}
					try (final var reader = new java.io.StringReader("a")) {
						reader.read();
					}
					int result = switch (n) {
						case 0, 1:
						yield 1;
						default:
						yield 2;
					};
				}
				""".stripTrailing().replace("\n", System.lineSeparator()));
		});
	}
}
