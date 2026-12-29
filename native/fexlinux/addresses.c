// The computer's network addresses for the Linux Wine (its nsiproxy.so): glibc's getifaddrs() first gives its netlink
// socket an address, and Android refuses apps that. The question itself is allowed, and so is asking for a card's name
// and flags; Android's own C library does it the same way. The card's number it may only ask for on a network socket.
#include <errno.h>
#include <ifaddrs.h>
#include <linux/netlink.h>
#include <linux/rtnetlink.h>
#include <net/if.h>
#include <netinet/in.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <unistd.h>

unsigned if_nametoindex(const char *name)
{
    int s = socket(AF_INET, SOCK_DGRAM | SOCK_CLOEXEC, 0), no;
    struct ifreq card;

    if (s == -1) return 0;
    memset(&card, 0, sizeof(card)); strncpy(card.ifr_name, name, IF_NAMESIZE - 1);
    no = ioctl(s, SIOCGIFINDEX, &card);
    close(s);
    return no ? 0 : card.ifr_ifindex;
}

struct entry { struct ifaddrs a; char name[IF_NAMESIZE]; union { struct sockaddr sa; struct sockaddr_in v4; struct sockaddr_in6 v6; } addr, mask, far; };

void freeifaddrs(struct ifaddrs *list) { while (list) { struct ifaddrs *next = list->ifa_next; free(list); list = next; } }

static struct sockaddr *address(void *to, int family, const void *bytes, unsigned index)
{
    if (family == AF_INET) { struct sockaddr_in *s = to; s->sin_family = AF_INET; memcpy(&s->sin_addr, bytes, 4); }
    else
    {
        struct sockaddr_in6 *s = to; s->sin6_family = AF_INET6; memcpy(&s->sin6_addr, bytes, 16);
        if (IN6_IS_ADDR_LINKLOCAL(&s->sin6_addr)) s->sin6_scope_id = index;
    }
    return to;
}

// 0: read on, 1: that was all, -1: no
static int answer(int cards, const struct nlmsghdr *m, unsigned length, struct ifaddrs ***end)
{
    for (; NLMSG_OK(m, length); m = NLMSG_NEXT(m, length))
    {
        const struct ifaddrmsg *is = NLMSG_DATA(m);
        const struct rtattr *r = IFA_RTA(is);
        const void *own = NULL, *peer = NULL;
        unsigned char mask[16] = {0};
        int left, i, size;
        struct ifreq card;
        struct entry *e;

        if (m->nlmsg_type == NLMSG_DONE) return 1;
        if (m->nlmsg_type == NLMSG_ERROR) { errno = -((const struct nlmsgerr *)NLMSG_DATA(m))->error; return -1; }
        if (m->nlmsg_type != RTM_NEWADDR || (is->ifa_family != AF_INET && is->ifa_family != AF_INET6)) continue;
        size = is->ifa_family == AF_INET ? 4 : 16;
        for (left = IFA_PAYLOAD(m); RTA_OK(r, left); r = RTA_NEXT(r, left))
            if (RTA_PAYLOAD(r) < (unsigned)size) continue;
            else if (r->rta_type == IFA_LOCAL) own = RTA_DATA(r);
            else if (r->rta_type == IFA_ADDRESS) peer = RTA_DATA(r);
        if (!own) { own = peer; peer = NULL; }
        memset(&card, 0, sizeof(card)); card.ifr_ifindex = is->ifa_index;
        if (!own || ioctl(cards, SIOCGIFNAME, &card)) continue;
        if (!(e = calloc(1, sizeof(*e)))) return -1;
        memcpy(e->name, card.ifr_name, sizeof(e->name) - 1);
        e->a.ifa_name = e->name;
        if (!ioctl(cards, SIOCGIFFLAGS, &card)) e->a.ifa_flags = (unsigned short)card.ifr_flags;
        e->a.ifa_addr = address(&e->addr, is->ifa_family, own, is->ifa_index);
        for (i = 0; i < is->ifa_prefixlen && i < size * 8; i++) mask[i / 8] |= 0x80 >> (i % 8);
        e->a.ifa_netmask = address(&e->mask, is->ifa_family, mask, 0);
        if (peer) e->a.ifa_dstaddr = address(&e->far, is->ifa_family, peer, is->ifa_index);
        **end = &e->a; *end = &e->a.ifa_next;
    }
    return 0;
}

int getifaddrs(struct ifaddrs **list)
{
    struct { struct nlmsghdr m; struct rtgenmsg g; } ask = { { NLMSG_LENGTH(sizeof(struct rtgenmsg)), RTM_GETADDR, NLM_F_REQUEST | NLM_F_DUMP, 1, 0 }, { AF_UNSPEC } };
    struct sockaddr_nl kernel = { .nl_family = AF_NETLINK };
    union { struct nlmsghdr m; char b[32768]; } *in = malloc(sizeof(*in));
    int s = socket(AF_NETLINK, SOCK_RAW | SOCK_CLOEXEC, NETLINK_ROUTE), cards = socket(AF_INET, SOCK_DGRAM | SOCK_CLOEXEC, 0), done = -1, why;
    struct ifaddrs **end = list;

    *list = NULL;
    if (in && s != -1 && cards != -1 && sendto(s, &ask, ask.m.nlmsg_len, 0, (struct sockaddr *)&kernel, sizeof(kernel)) != -1)
        do
        {
            ssize_t n = recv(s, in, sizeof(*in), 0);
            if (n < 0 && errno == EINTR) { done = 0; continue; }
            done = n <= 0 ? -1 : answer(cards, &in->m, n, &end);
        } while (!done);
    why = errno;
    if (s != -1) close(s);
    if (cards != -1) close(cards);
    free(in);
    if (done == 1) return 0;
    freeifaddrs(*list); *list = NULL; errno = why;
    return -1;
}
