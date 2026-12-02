package dev.sqlghost;
import java.util.Arrays;
/** Compare bounded editor-window parsing across versioned plugin JARs. */
public class ContextBoundaryPerformance {
 public static void main(String[] args) {
  String doc=("SELECT * FROM Artist a;\n".repeat(10000))+"SELECT * FROM Album a WHERE a.";
  String sql=doc.substring(Math.max(0,doc.length()-SqlCompletionContext.WINDOW));
  for(int i=0;i<1000;i++)SqlCompletionContext.activeStatement(sql,sql.length());
  long[] samples=new long[3000];int checksum=0;
  for(int i=0;i<samples.length;i++){long now=System.nanoTime();checksum+=SqlCompletionContext.activeStatement(sql,sql.length()).start();samples[i]=System.nanoTime()-now;}
  Arrays.sort(samples);System.out.printf("%s n=%d window=%d p50=%.4fms p95=%.4fms p99=%.4fms checksum=%d%n",args[0],samples.length,sql.length(),samples[1500]/1e6,samples[2849]/1e6,samples[2969]/1e6,checksum);
 }
}
