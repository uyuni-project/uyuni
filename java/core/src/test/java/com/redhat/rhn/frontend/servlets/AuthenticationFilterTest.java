/*
 * Copyright (c) 2009--2014 Red Hat, Inc.
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */
package com.redhat.rhn.frontend.servlets;

import static org.junit.jupiter.api.Assertions.assertFalse;

import com.redhat.rhn.frontend.security.AuthenticationService;
import com.redhat.rhn.frontend.security.PxtAuthenticationService;
import com.redhat.rhn.testing.MockObjectTestCase;

import org.jmock.Expectations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Vector;
import java.util.stream.Stream;

import jakarta.servlet.FilterChain;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * AuthFilterTest
 */
public class AuthenticationFilterTest extends MockObjectTestCase {

    private class AuthenticationFilterStub extends AuthenticationFilter {
        @Override
        public void setAuthenticationService(AuthenticationService service) {
            super.setAuthenticationService(service);
        }
    }

    private AuthenticationFilterStub filter;

    private HttpServletRequest mockRequest;
    private HttpServletResponse mockResponse;
    private FilterChain mockFilterChain;
    private RequestDispatcher mockDispatcher;

    private AuthenticationService mockAuthService;

    @BeforeEach
    public void setUp() {
        filter = new AuthenticationFilterStub();

        mockRequest = mock(HttpServletRequest.class);
        mockResponse = mock(HttpServletResponse.class);
        mockFilterChain = mock(FilterChain.class);
        mockAuthService = mock(AuthenticationService.class);
        mockDispatcher = mock(RequestDispatcher.class);

        filter.setAuthenticationService(mockAuthService);
    }

    private void setDefaultStubs(String method, String path, String csrfToken) {
        context().checking(new Expectations() { {
            allowing(mockRequest).getRequestURI();
            will(returnValue("/rhn" + path));
            allowing(mockRequest).getRequestDispatcher(with(any(String.class)));
            will(returnValue(mockDispatcher));
            allowing(mockRequest).getHeaders(with(any(String.class)));
            returnValue(new Vector<String>().elements());
            allowing(mockRequest).getRemoteAddr();
            returnValue("aaa.bbb.ccc.ddd");
            allowing(mockRequest).getMethod();
            will(returnValue(method));
            allowing(mockRequest).getContentType();
            will(returnValue(null));
            allowing(mockRequest).getAttribute("session");
            will(returnValue(null));
            allowing(mockRequest).setAttribute(with("session"), with(aNull(String.class)));
            allowing(mockRequest).setAttribute(
                    with(any(String.class)),
                    with(any(Object.class)));
            allowing(mockRequest).getCookies();
            will(returnValue(null));
            allowing(mockRequest).getServletPath();
            will(returnValue(path));
            allowing(mockRequest).getHeader("X-CSRF-Token");
            will(returnValue(csrfToken));
            allowing(mockRequest).getHeader(with(any(String.class)));
            will(returnValue(null));
        } });
    }

    private HttpServletRequest getRequest() {
        return mockRequest;
    }

    private HttpServletResponse getResponse() {
        return mockResponse;
    }

    private FilterChain getFilterChain() {
        return mockFilterChain;
    }

    @Test
    public final void testDoFilterWhenAuthenticationSucceeds() throws Exception {
        setDefaultStubs("GET", "/YourRhn.do", null);
        context().checking(new Expectations() { {
            atLeast(1).of(mockAuthService).validate(with(any(HttpServletRequest.class)),
                    with(any(HttpServletResponse.class)));
            will(returnValue(true));
            oneOf(mockFilterChain).doFilter(with(any(HttpServletRequest.class)),
                    with(any(HttpServletResponse.class)));
            oneOf(mockAuthService).refresh(with(any(HttpServletRequest.class)),
                    with(any(HttpServletResponse.class)));
        } });

        filter.doFilter(getRequest(), getResponse(), getFilterChain());
    }

    @Test
    public final void testDoFilterWhenAuthenticationFails() throws Exception {
        setDefaultStubs("GET", "/YourRhn.do", null);
        context().checking(new Expectations() { {
            atLeast(1).of(mockAuthService).validate(with(any(HttpServletRequest.class)),
                    with(any(HttpServletResponse.class)));
            will(returnValue(false));
            oneOf(mockAuthService).redirectToLogin(with(any(HttpServletRequest.class)),
                    with(any(HttpServletResponse.class)));
        } });

        filter.doFilter(getRequest(), getResponse(), getFilterChain());
    }

    static Stream<Arguments> snapshotCsrfCases() {
        return Stream.of("create", "delete").flatMap(operation -> Stream.of(
                Arguments.of(operation, null, false),
                Arguments.of(operation, "wrong-token", false),
                Arguments.of(operation, "session-token", true)));
    }

    @ParameterizedTest
    @MethodSource("snapshotCsrfCases")
    public void testSnapshotPostValidatesCsrfToken(String operation, String token, boolean allowed) throws Exception {
        setDefaultStubs("POST", "/manager/systems/details/snapshots/" + operation + "/1", token);
        assertFalse(new PxtAuthenticationService() { }.skipCsfr(mockRequest));

        HttpSession session = mock(HttpSession.class);
        context().checking(new Expectations() { {
            oneOf(mockAuthService).validate(mockRequest, mockResponse);
            will(returnValue(true));
            oneOf(mockAuthService).skipCsfr(mockRequest);
            will(returnValue(false));
            allowing(mockRequest).getSession();
            will(returnValue(session));
            allowing(session).getAttribute("csrf_token");
            will(returnValue("session-token"));
            allowing(mockRequest).getParameter("csrf_token");
            will(returnValue(null));
            if (allowed) {
                oneOf(mockFilterChain).doFilter(mockRequest, mockResponse);
                oneOf(mockAuthService).refresh(mockRequest, mockResponse);
            }
            else {
                oneOf(mockResponse).sendError(HttpServletResponse.SC_UNAUTHORIZED);
            }
        } });

        filter.doFilter(getRequest(), getResponse(), getFilterChain());
    }
}
