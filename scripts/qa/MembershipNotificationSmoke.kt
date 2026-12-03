package com.mochyy.mochymusic.guardian
fun main() {
    val n = 1800000000L
    val d = 86400L
    val m = MembershipNotificationPolicy::milestone
    check(m(null,n,"active")==0)
    check(m(n+31*d,n,"active")==0)
    check(m(n+30*d,n,"active")==1)
    check(m(n+7*d,n,"active")==2)
    check(m(n+3*d,n,"active")==4)
    check(m(n+d,n,"active")==8)
    check(m(n,n,"expired")==16)
    check(m(n,n,"active")==0)
    check(m(n+d,n,"expired")==0)
    check(m(n-1,n,"suspended")==0)
    check(m(n-1,n,"revoked")==0)
    check(m(n+d,0,"active")==0)
    check(!MembershipNotificationPolicy.pending(2,2))
    check(!MembershipNotificationPolicy.pending(8,4))
    check(MembershipNotificationPolicy.pending(2,4))
    check(MembershipNotificationPolicy.pending(0,16))
    val online = MembershipNotificationPolicy::networkAllowed
    check(online(false,false))
    check(!online(true,false))
    check(!online(false,true))
    check(!online(true,true))
    check(!online(null,false))
    check(!online(null,true))
    println("PASS: 22 membership notification policy checks")
}
