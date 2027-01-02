package com.transiva.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class DepositPollingPolicyTest {
    @Test public void cadenceAndBackoff() {
        DepositPollingPolicy p=new DepositPollingPolicy();p.invoice("a",1000);
        range(p.delay(2000,false),10000,12000);
        range(p.delay(62000,false),20000,24000);
        range(p.delay(190000,false),30000,36000);
        range(p.delay(2000,true),30000,36000);
        range(p.failed(2000),20000,24000);
        range(p.failed(2000),40000,48000);
        range(p.failed(2000),80000,96000);
        range(p.failed(2000),120000,120000);
        p.invoice("a",4000);range(p.delay(4000,false),120000,120000);
        p.success();range(p.delay(4000,false),10000,12000);
        p.invoice("b",200000);range(p.delay(200001,false),10000,12000);
    }
    private static void range(long value,long lo,long hi){assertTrue(value>=lo&&value<=hi);}
}
