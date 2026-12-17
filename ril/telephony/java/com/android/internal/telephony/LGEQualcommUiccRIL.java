/*
 * Copyright (C) 2011 The CyanogenMod Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.internal.telephony;

import static com.android.internal.telephony.RILConstants.*;

import android.content.Context;
import android.os.AsyncResult;
import android.os.Message;
import android.os.Parcel;
import android.util.Log;

import com.android.internal.telephony.DataCallState;
import com.android.internal.telephony.gsm.NetworkInfo;
import com.android.internal.telephony.IccCardApplication;
import com.android.internal.telephony.IccCardStatus;

import java.util.ArrayList;

/**
 * Custom Qualcomm No SimReady RIL for the LG E400 (CAF UICC RIL: the stock framework
 * reads three subscription app indexes in the card status and sends the AID with
 * the SIM requests)
 *
 * {@hide}
 */
public class LGEQualcommUiccRIL extends QualcommNoSimReadyRIL implements CommandsInterface {
    protected String mAid;

    public LGEQualcommUiccRIL(Context context) {
        super(context);
    }

    public LGEQualcommUiccRIL(Context context, int networkMode, int cdmaSubscription) {
        super(context, networkMode, cdmaSubscription);
    }

    @Override
    public void
    deactivateDataCall(int cid, Message result) {
        RILRequest rr
                = RILRequest.obtain(RIL_REQUEST_DEACTIVATE_DATA_CALL, result);

        rr.mp.writeInt(2);
        rr.mp.writeString(Integer.toString(cid));
        rr.mp.writeString("0");

        if (RILJ_LOGD) riljLog(rr.serialString() + "> " +
                requestToString(rr.mRequest) + " " + cid);

        send(rr);
    }

    @Override
    public void
    getIMSI(Message result) {
        RILRequest rr = RILRequest.obtain(RIL_REQUEST_GET_IMSI, result);

        rr.mp.writeInt(1);
        rr.mp.writeString(mAid);

        if (RILJ_LOGD) riljLog(rr.serialString() +
                              "> getIMSI:RIL_REQUEST_GET_IMSI " +
                              RIL_REQUEST_GET_IMSI +
                              " aid: " + mAid +
                              " " + requestToString(rr.mRequest));

        send(rr);
    }

    @Override
    public void
    iccIO (int command, int fileid, String path, int p1, int p2, int p3,
            String data, String pin2, Message result) {
        //Note: This RIL request has not been renamed to ICC,
        //       but this request is also valid for SIM and RUIM
        RILRequest rr
                = RILRequest.obtain(RIL_REQUEST_SIM_IO, result);

        rr.mp.writeInt(command);
        rr.mp.writeInt(fileid);
        rr.mp.writeString(path);
        rr.mp.writeInt(p1);
        rr.mp.writeInt(p2);
        rr.mp.writeInt(p3);
        rr.mp.writeString(data);
        rr.mp.writeString(pin2);
        rr.mp.writeString(mAid);

        if (RILJ_LOGD) riljLog(rr.serialString() + "> iccIO: "
                    + " aid: " + mAid + " "
                    + requestToString(rr.mRequest)
                    + " 0x" + Integer.toHexString(command)
                    + " 0x" + Integer.toHexString(fileid) + " "
                    + " path: " + path + ","
                    + p1 + "," + p2 + "," + p3);

        send(rr);
    }

    @Override
    public void
    queryFacilityLock (String facility, String password, int serviceClass,
                            Message response) {
        RILRequest rr = RILRequest.obtain(RIL_REQUEST_QUERY_FACILITY_LOCK, response);

        if (RILJ_LOGD) riljLog(rr.serialString() + "> " + requestToString(rr.mRequest)
                    + " aid: " + mAid + " facility: " + facility);

        // count strings
        rr.mp.writeInt(4);

        rr.mp.writeString(facility);
        rr.mp.writeString(password);
        rr.mp.writeString(Integer.toString(serviceClass));
        rr.mp.writeString(mAid);

        send(rr);
    }

    @Override
    public void
    setFacilityLock (String facility, boolean lockState, String password,
                        int serviceClass, Message response) {
        String lockString;
        RILRequest rr
                = RILRequest.obtain(RIL_REQUEST_SET_FACILITY_LOCK, response);

        if (RILJ_LOGD) riljLog(rr.serialString() + "> " + requestToString(rr.mRequest)
                    + " aid: " + mAid + " facility: " + facility
                    + " lockstate: " + lockState);

        // count strings
        rr.mp.writeInt(5);

        rr.mp.writeString(facility);
        lockString = (lockState)?"1":"0";
        rr.mp.writeString(lockString);
        rr.mp.writeString(password);
        rr.mp.writeString(Integer.toString(serviceClass));
        rr.mp.writeString(mAid);

        send(rr);
    }

    @Override
    protected Object
    responseIccCardStatus(Parcel p) {
        IccCardApplication ca;

        IccCardStatus status = new IccCardStatus();
        status.setCardState(p.readInt());
        status.setUniversalPinState(p.readInt());
        status.setGsmUmtsSubscriptionAppIndex(p.readInt());
        status.setCdmaSubscriptionAppIndex(p.readInt());
        // The stock libril writes the IMS subscription app index too (the stock
        // framework's RIL.responseIccCardStatus reads it); GB's IccCardStatus has none.
        p.readInt();
        int numApplications = p.readInt();

        // limit to maximum allowed applications
        if (numApplications > IccCardStatus.CARD_MAX_APPS) {
            numApplications = IccCardStatus.CARD_MAX_APPS;
        }
        status.setNumApplications(numApplications);

        for (int i = 0 ; i < numApplications ; i++) {
            ca = new IccCardApplication();
            ca.app_type       = ca.AppTypeFromRILInt(p.readInt());
            ca.app_state      = ca.AppStateFromRILInt(p.readInt());
            ca.perso_substate = ca.PersoSubstateFromRILInt(p.readInt());
            ca.aid            = p.readString();
            ca.app_label      = p.readString();
            ca.pin1_replaced  = p.readInt();
            ca.pin1           = p.readInt();
            ca.pin2           = p.readInt();
            status.addApplication(ca);
        }

        int appIndex = -1;
        if (mPhoneType == RILConstants.CDMA_PHONE) {
            appIndex = status.getCdmaSubscriptionAppIndex();
            Log.d(LOG_TAG, "This is a CDMA PHONE " + appIndex);
        } else {
            appIndex = status.getGsmUmtsSubscriptionAppIndex();
            Log.d(LOG_TAG, "This is a GSM PHONE " + appIndex);
        }

        IccCardApplication application = null;
        if (appIndex >= 0 && appIndex < numApplications) {
            application = status.getApplication(appIndex);
        } else if (numApplications > 0) {
            // The IccHandler of QualcommNoSimReadyRIL calls getApplication(appIndex)
            // without checking it, and its thread dies on -1 (SIM being inserted:
            // apps=1 but the subscription index is still -1). IccCard needs the
            // indexes at -1 too, to report the card as absent instead of reading
            // an application that is not in the list.
            Log.w(LOG_TAG, "Subscription app index " + appIndex + " is invalid, treating the card as having no applications");
            numApplications = 0;
            status.setNumApplications(0);
            status.setGsmUmtsSubscriptionAppIndex(-1);
            status.setCdmaSubscriptionAppIndex(-1);
        }
        mAid = application != null ? application.aid : null;
        if (RILJ_LOGD) {
            riljLog("card status: state=" + status.getCardState() + " apps=" + numApplications
                    + " gsmIdx=" + status.getGsmUmtsSubscriptionAppIndex()
                    + " cdmaIdx=" + status.getCdmaSubscriptionAppIndex());
            for (int i = 0; i < numApplications; i++) {
                IccCardApplication a = status.getApplication(i);
                riljLog("  app" + i + " type=" + a.app_type + " state=" + a.app_state
                        + " perso=" + a.perso_substate + " pin1=" + a.pin1
                        + " aid=" + a.aid);
            }
        }

        return status;
    }

    // The stock libril (RIL version 6) answers SETUP_DATA_CALL and sends
    // DATA_CALL_LIST_CHANGED as: version, num and, per call, status, cid, active, type,
    // ifname, addresses, dnses, gateways (no suspendRetryTime; checked on a raw parcel).
    // GB's DataConnection expects {cid, ifname, ip} strings for SETUP_DATA_CALL and the
    // old {cid, active, type, apn, address} list, so the reply was misparsed
    // (NumberFormatException in DataConnection.onSetupConnectionCompleted) and mobile
    // data stayed in CONNECTING.
    @Override
    protected void
    processSolicited(Parcel p) {
        int pos = p.dataPosition();
        int serial = p.readInt();
        int error = p.readInt();
        boolean setupDataCall = false;

        synchronized (mRequestsList) {
            for (RILRequest r : mRequestsList) {
                if (r.mSerial == serial) {
                    setupDataCall = (r.mRequest == RIL_REQUEST_SETUP_DATA_CALL);
                    break;
                }
            }
        }

        if (setupDataCall && error == 0) {
            RILRequest rr = findAndRemoveRequestFromList(serial);
            if (rr != null) {
                Object ret = null;
                Throwable failure = null;
                try {
                    ret = responseSetupDataCall(p);
                } catch (Throwable tr) {
                    Log.w(LOG_TAG, rr.serialString() + "< SETUP_DATA_CALL exception, possible invalid RIL response", tr);
                    failure = tr;
                }

                if (failure == null && ret == null) {
                    // the call failed in the modem (status != 0)
                    rr.onError(RILConstants.GENERIC_FAILURE, null);
                    rr.release();
                    return;
                }

                if (RILJ_LOGD && failure == null) {
                    riljLog(rr.serialString() + "< " + requestToString(rr.mRequest)
                            + " " + retToString(rr.mRequest, ret));
                }
                if (rr.mResult != null) {
                    AsyncResult.forMessage(rr.mResult, ret, failure);
                    rr.mResult.sendToTarget();
                }
                rr.release();
                return;
            }
        }

        p.setDataPosition(pos);
        super.processSolicited(p);
    }

    protected Object
    responseSetupDataCall(Parcel p) {
        p.readInt();                       // RIL version
        int num = p.readInt();
        if (num < 1) {
            return null;
        }
        int status = p.readInt();
        int cid = p.readInt();
        p.readInt();                       // active
        p.readString();                    // type
        String ifname = p.readString();
        String addresses = p.readString();
        p.readString();                    // dnses (net.<if>.dns* are set by the blob)
        p.readString();                    // gateways
        if (status != 0) {
            return null;
        }
        String address = addresses != null ? addresses.split(" ")[0] : "";
        return new String[] { Integer.toString(cid), ifname, address };
    }

    @Override
    protected Object
    responseDataCallList(Parcel p) {
        p.readInt();                       // RIL version
        int num = p.readInt();
        ArrayList<DataCallState> response = new ArrayList<DataCallState>(num);

        for (int i = 0; i < num; i++) {
            DataCallState dataCall = new DataCallState();

            p.readInt();                   // status
            dataCall.cid = p.readInt();
            dataCall.active = p.readInt();
            dataCall.type = p.readString();
            p.readString();                // ifname
            String addresses = p.readString();
            p.readString();                // dnses
            p.readString();                // gateways
            dataCall.address = addresses != null ? addresses.split(" ")[0] : null;

            response.add(dataCall);
        }

        return response;
    }
}
