package dev.zexora.engine;
public final class ReplacementPolicyTest {
 private ReplacementPolicyTest(){}
 public static void run(){
  var gate=new ReplacementPolicy.Gate();
  var ready=new ReplacementPolicy.Proof(true,true,true,true,true,true);
  int[] calls={0,0};
  Runnable n=()->calls[0]++,v=()->calls[1]++;
  gate.draw(false,ready,n,v);
  gate.draw(true,null,n,v);
  for(int i=0;i<6;i++){
   boolean[] p={true,true,true,true,true,true};p[i]=false;
   gate.draw(true,new ReplacementPolicy.Proof(p[0],p[1],p[2],p[3],p[4],p[5]),n,v);
  }
  if(calls[0]!=0||calls[1]!=8)throw new IllegalStateException("Unsafe replacement");
  gate.draw(true,ready,n,v);
  if(calls[0]!=1||calls[1]!=8)throw new IllegalStateException("Duplicate draw");
  gate.draw(true,ready,()->{throw new IllegalStateException("Injected test failure");},v);
  gate.draw(true,ready,n,v);
  if(calls[0]!=1||calls[1]!=10)throw new IllegalStateException("Fallback failed");
  org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Alpha3: replacement policy checks OK");
 }
}
