package com.transiva.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class LocalRouteRecoveryGateV70Test {
 @Test public void boundedRecoveryPerTarget(){
  LocalRouteRecoveryGate gate=new LocalRouteRecoveryGate();
  gate.observe("a",true,1000);
  assertFalse(gate.take("a",5999,true));
  assertTrue(gate.take("a",6000,true));
  gate.observe("a",true,7000);
  assertFalse(gate.take("a",24999,true));
  assertTrue(gate.take("a",25000,true));
  gate.observe("a",true,26000);
  assertFalse(gate.take("a",100000,true));
  gate.observe("b",true,100000);
  assertFalse(gate.take("a",105000,true));
  assertTrue(gate.take("b",105000,true));
 }
}
